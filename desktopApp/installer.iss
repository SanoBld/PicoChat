; PicoChat Windows installer (Inno Setup), same installer as the Flutter app.
; Compiled by .github/workflows/build-desktop.yml, after ./gradlew :desktopApp:createDistributable
;
; Usage: ISCC.exe desktopApp\installer.iss      (APP_VERSION env var = e.g. "1.0.0")
;
; An in-app updater can download PicoChat-Setup.exe and start it with
; /SILENT /SUPPRESSMSGBOXES /CLOSEAPPLICATIONS /RESTARTAPPLICATIONS: those switches are Inno Setup's.
; Installed for the current user (no admin prompt), so a silent update never stops on a UAC window.

#define MyAppExeName "PicoChat.exe"
#define MyAppVersion GetEnv("APP_VERSION")
#define MyAppArch GetEnv("APP_ARCH")
#if MyAppArch == ""
  #define MyAppArch "x64"
#endif
#if MyAppVersion == ""
  #define MyAppVersion "0.0.0-dev"
#endif
; Numbers only (5.1.0 for 5.1.0-beta): Windows needs it for the "File version" of the installer
#define MyAppVersionNum GetEnv("APP_VERSION_NUM")
#if MyAppVersionNum == ""
  #define MyAppVersionNum "0.0.0"
#endif
#define MyAppUrl "https://github.com/SanoBld/PicoChat"
#define MyAppYear GetDateTimeString('yyyy', '', '')

[Setup]
; Unique to PicoChat, and the same as its Flutter installer, so this updates it in place.
; Never reuse the LastStats id here: Windows would replace that app.
AppId={{45FD41E5-7804-4F29-B36C-5C8B95DDEA9E}
AppName=PicoChat
AppVersion={#MyAppVersion}
AppVerName=PicoChat {#MyAppVersion}
AppPublisher=SanoBld
AppPublisherURL={#MyAppUrl}
AppSupportURL={#MyAppUrl}/issues
AppUpdatesURL={#MyAppUrl}/releases
AppCopyright=Copyright (C) {#MyAppYear} SanoBld. Free software under the GNU GPL v3.
AppComments=Private AI chat that runs 100% on your device
AppContact={#MyAppUrl}/issues
UninstallDisplayName=PicoChat
DefaultDirName={autopf}\PicoChat
DefaultGroupName=PicoChat
UninstallDisplayIcon={app}\{#MyAppExeName}
#if MyAppArch == "arm64"
OutputBaseFilename=PicoChat-Setup-arm64
#else
OutputBaseFilename=PicoChat-Setup
#endif
OutputDir=installer_output
Compression=lzma
SolidCompression=yes
SetupIconFile=icons\icon.ico
WizardStyle=modern
DisableProgramGroupPage=yes
; Per-user install by default (no admin rights); the person can still pick "all users" in the dialog
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
CloseApplications=yes
RestartApplications=yes
; Details tab of the installer's properties
VersionInfoDescription=PicoChat installer
VersionInfoCompany=SanoBld
VersionInfoCopyright=Copyright (C) {#MyAppYear} SanoBld
VersionInfoProductName=PicoChat
VersionInfoVersion={#MyAppVersionNum}
VersionInfoTextVersion={#MyAppVersion}
VersionInfoProductVersion={#MyAppVersionNum}
VersionInfoProductTextVersion={#MyAppVersion}
#if MyAppArch == "arm64"
ArchitecturesInstallIn64BitMode=arm64
ArchitecturesAllowed=arm64
#else
ArchitecturesInstallIn64BitMode=x64compatible
ArchitecturesAllowed=x64compatible
#endif

[Languages]
Name: "english";           MessagesFile: "compiler:Default.isl"
Name: "french";            MessagesFile: "compiler:Languages\French.isl"
Name: "spanish";           MessagesFile: "compiler:Languages\Spanish.isl"
Name: "german";            MessagesFile: "compiler:Languages\German.isl"
Name: "italian";           MessagesFile: "compiler:Languages\Italian.isl"
Name: "portuguese";        MessagesFile: "compiler:Languages\Portuguese.isl"
Name: "japanese";          MessagesFile: "compiler:Languages\Japanese.isl"
Name: "russian";           MessagesFile: "compiler:Languages\Russian.isl"
Name: "arabic";            MessagesFile: "compiler:Languages\Arabic.isl"
; Chinese (Simplified) is not bundled with Inno Setup: left out, as in the Flutter app.

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[InstallDelete]
; Remove files left by the old Flutter version.
Type: filesandordirs; Name: "{app}\data"
Type: files; Name: "{app}\*.dll"

[Files]
Source: "build\compose\binaries\main\app\PicoChat\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
Name: "{group}\PicoChat"; Filename: "{app}\{#MyAppExeName}"; AppUserModelID: "SanoBld.PicoChat"
Name: "{group}\{cm:UninstallProgram,PicoChat}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\PicoChat"; Filename: "{app}\{#MyAppExeName}"; Tasks: desktopicon

[Registry]
; "Open with > PicoChat" on documents and photos, without taking them over
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\shell\open\command"; ValueType: string; ValueData: """{app}\{#MyAppExeName}"" ""%1"""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".pdf"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".docx"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".xlsx"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".pptx"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".odt"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".txt"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".md"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".csv"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".json"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".png"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".jpg"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".jpeg"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#MyAppExeName}\SupportedTypes"; ValueType: string; ValueName: ".webp"; ValueData: ""
; picochat:// links
Root: HKA; Subkey: "Software\Classes\picochat"; ValueType: string; ValueData: "URL:PicoChat"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\picochat"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\picochat\shell\open\command"; ValueType: string; ValueData: """{app}\{#MyAppExeName}"" ""%1"""
; "Open with the session" is set by the app itself: the uninstaller takes it away
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: none; ValueName: "PicoChat"; Flags: dontcreatekey uninsdeletevalue

[Run]
; Normal install: "Launch PicoChat" tick box on the last page
Filename: "{app}\{#MyAppExeName}"; Description: "{cm:LaunchProgram,PicoChat}"; Flags: nowait postinstall skipifsilent
; Silent update started by the app: the app closed itself first, so open it again when done
Filename: "{app}\{#MyAppExeName}"; Flags: nowait; Check: WizardSilent
