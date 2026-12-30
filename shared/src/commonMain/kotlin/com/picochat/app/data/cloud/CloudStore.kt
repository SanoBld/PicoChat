package com.picochat.app.data.cloud

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.store.Prefs
import com.picochat.app.util.Disk
import com.picochat.app.util.newId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

const val CLOUD_PREFIX = "cloud:"

/** One account with the person's own API key. */
@Serializable
data class CloudAccount(
    val id: String = newId(),
    val provider: CloudProvider,
    val name: String = provider.shortName,
    @SerialName("key") val apiKey: String = "",
    /** "" = the provider's official address. */
    @SerialName("url") val baseUrl: String = "",
    val models: List<CloudModelInfo> = emptyList(),
) {
    val effectiveBaseUrl: String get() = baseUrl.trim().ifEmpty { provider.defaultBaseUrl }

    /** A key (when the service needs one) and an address are set. */
    val ready: Boolean get() = (apiKey.isNotBlank() || !provider.keyRequired) && effectiveBaseUrl.isNotEmpty()

    // Never print the key by accident.
    override fun toString(): String = "CloudAccount($id, ${provider.id}, $name)"
}

/** One selectable cloud model = an account + one of its models. */
data class CloudModel(val account: CloudAccount, val info: CloudModelInfo) {
    /** Stored in Prefs.activeCloud and in Conversation.modelId. */
    val id: String get() = "$CLOUD_PREFIX${account.id}/${info.id}"
    val displayName: String get() = info.name
    val provider: CloudProvider get() = account.provider
    val subtitle: String
        get() = if (account.name == provider.shortName) provider.shortName else "${provider.shortName} · ${account.name}"
}

/** Cloud accounts (cloud.json). API keys are never in a backup or a sync, and only go to the account's own server. */
object CloudStore {
    private val _accounts = MutableStateFlow<List<CloudAccount>>(emptyList())
    val accounts: StateFlow<List<CloudAccount>> = _accounts
    private val serializer = ListSerializer(CloudAccount.serializer())

    private fun file() = Disk.dir("data") + "/cloud.json"

    fun load() {
        val txt = Disk.readText(file()) ?: return
        _accounts.value = runCatching { AppJson.decodeFromString(serializer, txt) }.getOrNull().orEmpty()
    }

    fun accountById(id: String): CloudAccount? = _accounts.value.firstOrNull { it.id == id }

    /** Every model of every usable account. */
    fun models(): List<CloudModel> = _accounts.value.filter { it.ready }.flatMap { a -> a.models.map { CloudModel(a, it) } }

    /** Models that can chat (picture-only models are left out). */
    fun chatModels(): List<CloudModel> = models().filterNot { it.info.imageOnly }

    /** Models that can make pictures. */
    fun imageModels(): List<CloudModel> = models().filter { it.info.image }

    /** Model that draws for [chat]: itself, another one of its account, else any picture model. */
    fun painterFor(chat: CloudModel): CloudModel? {
        if (chat.info.image) return chat
        return chat.account.models.firstOrNull { it.image }?.let { CloudModel(chat.account, it) } ?: imageModels().firstOrNull()
    }

    fun byId(id: String): CloudModel? {
        if (!id.startsWith(CLOUD_PREFIX)) return null
        val rest = id.removePrefix(CLOUD_PREFIX)
        val account = accountById(rest.substringBefore('/', ""))?.takeIf { it.ready } ?: return null
        val modelId = rest.substringAfter('/')
        return account.models.firstOrNull { it.id == modelId }?.let { CloudModel(account, it) }
    }

    /** Cloud model used for the chats, null when cloud AI is off or a local model is chosen. */
    fun active(): CloudModel? = if (Prefs.cloudEnabled.value) byId(Prefs.activeCloud.value) else null

    /** Adds the account, or replaces the one with the same id. */
    fun save(account: CloudAccount) {
        _accounts.update { list ->
            if (list.any { it.id == account.id }) list.map { if (it.id == account.id) account else it } else list + account
        }
        // A model that disappeared from the account can no longer be active.
        dropDeadSelection(account.id)
        write()
    }

    fun addModel(accountId: String, model: CloudModelInfo) {
        val a = accountById(accountId) ?: return
        if (a.models.none { it.id == model.id }) save(a.copy(models = a.models + model))
    }

    fun removeModel(accountId: String, modelId: String) {
        val a = accountById(accountId) ?: return
        save(a.copy(models = a.models.filterNot { it.id == modelId }))
    }

    fun remove(accountId: String) {
        _accounts.update { list -> list.filterNot { it.id == accountId } }
        dropDeadSelection(accountId)
        write()
    }

    /** Uses this cloud model for the chats (the local model choice is kept). */
    fun select(id: String) = Prefs.activeCloud.set(id)

    /** Back to the local models. */
    fun clearActive() {
        if (Prefs.activeCloud.value.isNotEmpty()) Prefs.activeCloud.set("")
    }

    /** Forgets every account and key. */
    fun clear() {
        _accounts.value = emptyList()
        clearActive()
        Disk.delete(file())
    }

    private fun dropDeadSelection(accountId: String) {
        val active = Prefs.activeCloud.value
        if (active.startsWith("$CLOUD_PREFIX$accountId/") && byId(active) == null) clearActive()
    }

    private fun write() {
        runCatching { Disk.writeAtomic(file(), AppJson.encodeToString(serializer, _accounts.value)) }
    }
}
