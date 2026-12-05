#define MyAppName "Scadicat"
#define MyAppVersion "1.0.0"
#define MyAppPublisher "ZeletA20-off"

[Setup]
AppId={{A5C9B0C2-7D31-4A92-9D6B-7C4F1E2A8D31}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
DefaultDirName=C:\scadicat
UsePreviousAppDir=yes
UninstallPreviousVersions=yes
DisableProgramGroupPage=yes
DefaultGroupName=Scadicat
OutputDir=dist
OutputBaseFilename=Scadicat-Setup
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
PrivilegesRequired=admin
CloseApplications=yes
RestartApplications=no
Uninstallable=yes
SetupLogging=yes

[Languages]
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl"

[Tasks]
Name: "desktopicon"; Description: "Создать ярлык на рабочем столе"; GroupDescription: "Дополнительные ярлыки:"; Flags: unchecked

[Files]
Source: "dist\Scadicat\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\Scadicat"; Filename: "{app}\Scadicat.exe"; WorkingDir: "{app}"
Name: "{autodesktop}\Scadicat"; Filename: "{app}\Scadicat.exe"; WorkingDir: "{app}"; Tasks: desktopicon

[Run]
Filename: "{app}\Scadicat.exe"; Description: "Запустить Scadicat"; Flags: postinstall nowait skipifsilent
