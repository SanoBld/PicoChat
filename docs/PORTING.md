# Porting map: Flutter -> Kotlin

One row per Kotlin file. `[x]` done, `[~]` partly done (see note), `[ ]` not started. Extra files not in the Flutter app: `ui/components/Clipboard.kt`, `domain/MemoryTags.kt`, `ui/components/BackHandler.kt`, `util/AppInfo.kt`, `util/Disk.kt`, `util/Http.kt`, `util/Time.kt`, `data/model/RecommendedModels.kt`, `engine/PlaceholderEngine.kt`, `domain/AnswerPipeline.kt`, `domain/Pictures.kt`, `domain/ChatHooks.kt`, `domain/PdfText.kt`, `domain/PdfWriter.kt`, `domain/AppServices.kt`, `data/sync/SyncCrypto.kt`, `util/FilePick.kt`, `util/Zip.kt`, `util/LocalNet.kt`, `util/ImageIo.kt`, `core/QrEncoder.kt`, `ui/components/QrCode.kt`, `ui/screens/models/DiscoverTab.kt`, `ui/screens/models/ModelSheets.kt`, `ui/screens/settings/NotificationsSettingsPage.kt`, `ui/screens/chat/{ChatComposer,EmptyChat,ChatSheets}.kt`, `util/DroppedFiles.kt`, `util/Bzip2.kt`, `util/Tar.kt`, `util/Downsampler.kt`, `platform/{Notifications,Share}.kt` (from LastStats). System features added after the port: `platform/{LaunchLinks,IncomingFiles,SystemStartup}.kt`, `LaunchBridge.kt` (iOS), `androidApp/.../{Incoming,QuickTiles,PicoWidget}.kt`, `desktopApp/.../{DesktopRequests,GlobalHotKey}.kt`, `iosApp/iosApp/PicoIntents.swift`.

| Done | Kotlin file | Flutter source |
|---|---|---|
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/model/ChatModels.kt` | `lib/models/chat_models.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/model/ModelModels.kt` | `lib/models/model_models.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/store/Prefs.kt` | `lib/app_state.dart, services/prefs.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/store/ChatStore.kt` | `lib/services/chat_store.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/store/MemoryStore.kt` | `lib/services/memory_store.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/ResetManager.kt` | `lib/services/reset.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/hf/HfService.kt` | `lib/services/hf_service.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/cloud/CloudProtocol.kt` | `lib/services/cloud/cloud_protocol.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/cloud/CloudEngine.kt` | `lib/services/cloud/cloud_engine.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/cloud/CloudStore.kt` | `lib/services/cloud/cloud_store.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/backup/BackupManager.kt` | `lib/services/backup.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/sync/SyncData.kt` | `lib/services/sync/sync_data.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/sync/SyncPrefs.kt` | `lib/services/sync/sync_prefs.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/data/sync/SyncService.kt` | `lib/services/sync/sync_service.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/engine/InferenceEngine.kt` | `lib/services/inference_engine.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/engine/LlamaEngine.kt` | `lib/services/llama_engine.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/ChatService.kt` | `lib/services/chat_service.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/CorePrompt.kt` | `lib/services/core_prompt.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/AutoCommands.kt` | `lib/services/auto_commands.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/Cards.kt` | `lib/services/cards.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/WebSearch.kt` | `lib/services/web_search.dart, services/web_intent.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/ImageLookup.kt` | `lib/services/image_lookup.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/Attachments.kt` | `lib/services/attachments.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/FileConvert.kt` | `lib/services/file_convert.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/FileOutput.kt` | `lib/services/file_output.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/ModelManager.kt` | `lib/services/model_manager.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/MapService.kt` | `lib/services/map_service.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/LocationService.kt` | `lib/services/location_service.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/DeviceData.kt` | `lib/services/device_data.dart, services/device_info.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/NotifService.kt` | `lib/services/notif_service.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/BackgroundService.kt` | `lib/services/background_service.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/Voice.kt` | `lib/services/voice.dart, services/sherpa_tts.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/VoiceInput.kt` | `lib/services/voice_input.dart, services/sherpa_stt.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/domain/SherpaModels.kt` | `lib/services/sherpa_models.dart` |
| [x] | `shared/src/androidMain/kotlin/com/picochat/app/platform/{PhoneData,Notifications,Device}.android.kt` | `android/.../DeviceBridge.kt, DownloadService.kt, PicoNotificationListener.kt` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/platform/AssistHost.kt`, `androidApp/.../{AssistActivity,PicoSession,MainActivity}.kt` | `android/.../AssistBridge.kt, AssistActivity.kt, PicoSession.kt, MainActivity.kt` |
| [x] | `shared/src/{android,desktop,ios}Main/kotlin/com/picochat/app/platform/{Voice,Sherpa,Device}.*.kt` | plugins `flutter_tts`, `speech_to_text`, `sherpa_onnx`, `geolocator` |
| [x] | `desktopApp/src/main/kotlin/com/picochat/app/DesktopTray.kt` | `lib/services/background_service.dart` (window and tray) |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/theme/Theme.kt` | `lib/main.dart, screens/settings/appearance_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/theme/Motion.kt` | `lib/theme/m3_motion.dart, theme/m3_interaction.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/theme/Shapes.kt` | `lib/theme/m3_shapes.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/M3Components.kt` | `lib/widgets/m3_components.dart, widgets/pc_segments.dart, widgets/pc_menu.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/Skeleton.kt` | `lib/widgets/skeleton.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/MarkdownLite.kt` | `lib/widgets/markdown_lite.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/PicoFace.kt` | `lib/widgets/pico_face.dart, widgets/pico_avatar.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/InfoCards.kt` | `lib/widgets/info_cards.dart, widgets/map_card.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/ErrorCard.kt` | `lib/widgets/error_card.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/ImageViewer.kt` | `lib/widgets/image_viewer.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/ChatToolsSheet.kt` | `lib/widgets/chat_tools_sheet.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/ImportMemorySheet.kt` | `lib/widgets/import_memory_sheet.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/BrandIcon.kt` | `lib/widgets/brand_icon.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/NetConsent.kt` | `lib/widgets/net_consent.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/BorderLight.kt` | `lib/widgets/opening_splash.dart` (border light only, no start animation) |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/components/AssistFx.kt` | `lib/widgets/assist_fx.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/intro/IntroScreen.kt` | `lib/screens/intro_screen.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/home/HomeScreen.kt` | `lib/screens/home_screen.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/home/ChatListScreen.kt` | `lib/screens/_sidebar.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/chat/ChatScreen.kt` | `lib/screens/_chat_view.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/chat/MessageView.kt` | `lib/screens/_chat_view.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/models/ModelsScreen.kt` | `lib/screens/_models_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/models/CloudStoreTab.kt` | `lib/screens/cloud_store_tab.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/about/AboutPage.kt` | `lib/screens/_about_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/voice/VoiceModeScreen.kt` | `lib/screens/voice_mode_screen.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/assist/AssistOverlay.kt` | `lib/screens/assist_overlay.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/SettingsPage.kt` | `lib/screens/_settings_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/SettingsRows.kt` | `lib/screens/settings/settings_rows.dart, settings_helpers.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/AppearancePage.kt` | `lib/screens/settings/appearance_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/ChatSettingsPage.kt` | `lib/screens/settings/chat_settings_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/CloudPage.kt` | `lib/screens/settings/cloud_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/ContextPage.kt` | `lib/screens/settings/context_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/HfPage.kt` | `lib/screens/settings/hf_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/LanguagePage.kt` | `lib/screens/settings/language_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/MemoryPage.kt` | `lib/screens/settings/memory_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/PrivacyPage.kt` | `lib/screens/settings/privacy_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/StoragePage.kt` | `lib/screens/settings/storage_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/BackupPage.kt` | `lib/screens/settings/backup_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/SyncPage.kt` | `lib/screens/settings/sync_page.dart, sync_widgets.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/AssistantPage.kt` | `lib/screens/settings/assistant_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/AccessSettingsPage.kt` | `lib/screens/settings/access_settings_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/BackgroundPage.kt` | `lib/screens/settings/background_page.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/ui/screens/settings/VoiceModelsRows.kt` | `lib/screens/settings/voice_models_rows.dart` |
| [x] | `l10n/Strings.kt` | `shared/src/commonMain/kotlin/com/picochat/app/lib/l10n/l10n.dart` |
| [x] | `l10n/SupportedLocales.kt` | `shared/src/commonMain/kotlin/com/picochat/app/lib/supported_locales.dart` |
| [x] | `shared/src/commonMain/kotlin/com/picochat/app/util/Ids.kt` | `lib/models/chat_models.dart (newId)` |
