; Installateur de Takbira pour Windows (Inno Setup 6) — installation pour l'utilisateur, sans droits administrateur.
; Compilé par la CI :
;   ISCC "/DAppVersion=V2 26.02.00" /DNumVersion=26.2.0.57 /DFileTag=v2.26.02.00 windows\installer.iss
; La progression de Takbira (dans %LOCALAPPDATA%\Takbira) est conservée lors d'une mise à jour ou d'une désinstallation.

#ifndef AppVersion
  #define AppVersion "V2 26.02.00"
#endif
#ifndef NumVersion
  #define NumVersion "26.2.0.0"
#endif
#ifndef FileTag
  #define FileTag "local"
#endif

[Setup]
AppId={{4B7D2E91-6A3C-4F58-B0E2-7C19D5A8F364}
AppName=Takbira
AppVersion={#AppVersion}
AppVerName=Takbira {#AppVersion}
AppPublisher=Takbira
AppCopyright=© 2026 Takbira. Tous droits réservés.
VersionInfoVersion={#NumVersion}
VersionInfoProductName=Takbira
VersionInfoDescription=Installateur de Takbira
DefaultDirName={localappdata}\Programs\Takbira
DefaultGroupName=Takbira
DisableProgramGroupPage=yes
DisableDirPage=auto
PrivilegesRequired=lowest
OutputDir=..\out
OutputBaseFilename=Takbira-Setup-{#FileTag}
SetupIconFile=IqraWin\app.ico
UninstallDisplayIcon={app}\Takbira.exe
UninstallDisplayName=Takbira
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
MinVersion=10.0
CloseApplications=yes
RestartApplications=no

[Languages]
Name: "fr"; MessagesFile: "compiler:Languages\French.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[Files]
Source: "IqraWin\bin\Release\net48\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs; Excludes: "*.pdb,*.xml"

[Icons]
Name: "{autoprograms}\Takbira"; Filename: "{app}\Takbira.exe"
Name: "{autodesktop}\Takbira"; Filename: "{app}\Takbira.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\Takbira.exe"; Description: "{cm:LaunchProgram,Takbira}"; Flags: nowait postinstall skipifsilent
