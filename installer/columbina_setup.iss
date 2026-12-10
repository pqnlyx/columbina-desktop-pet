; Inno Setup Script for Columbina Desktop Pet v2.0.0
#define MyAppName "哥伦比娅桌宠"
#define MyAppEnName "ColumbinaPet"
#define MyAppVersion "2.0.0"
#define MyAppExeName "ColumbinaPet.exe"

[Setup]
AppId={{8E9B3B1E-2C4A-4D7E-9A51-C010B1A00001}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppVerName={#MyAppName} v{#MyAppVersion}
AppPublisher=Columbina Pet Contributors
DefaultDirName={localappdata}\Programs\{#MyAppEnName}
DisableDirPage=no
UsePreviousAppDir=yes
DefaultGroupName={#MyAppName}
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
OutputDir=..\release
OutputBaseFilename=ColumbinaPet_v2.0_Windows_Setup
SetupIconFile=..\assets\icon.ico
UninstallDisplayIcon={app}\{#MyAppExeName}
WizardStyle=modern
WizardImageFile=wizard_large.bmp
WizardSmallImageFile=wizard_small.bmp
WizardImageStretch=no
Compression=lzma2
SolidCompression=yes

[Languages]
Name: "chinesesimplified"; MessagesFile: "ChineseSimplified.isl"

[Tasks]
Name: "desktopicon"; Description: "创建桌面快捷方式"; GroupDescription: "附加任务:"

[Files]
Source: "..\dist\ColumbinaPet\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; IconFilename: "{app}\_internal\assets\icon.ico"
Name: "{group}\卸载 {#MyAppName}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; IconFilename: "{app}\_internal\assets\icon.ico"; Tasks: desktopicon

[Run]
Filename: "{app}\{#MyAppExeName}"; Description: "立即启动 {#MyAppName}"; Flags: nowait postinstall skipifsilent

[Code]
procedure InitializeWizard();
begin
  { Columbina Pearl Moonlight & Lilac Mist (BGR hex in Pascal) }
  WizardForm.Color := $FCF0F4;
  WizardForm.MainPanel.Color := $FFF8FA;
  WizardForm.InnerPage.Color := $FCF0F4;
  WizardForm.WelcomePage.Color := $FFF8FA;
  WizardForm.FinishedPage.Color := $FFF8FA;
  WizardForm.PageNameLabel.Font.Color := $4D263B;
  WizardForm.PageDescriptionLabel.Font.Color := $92697D;
  WizardForm.WelcomeLabel1.Font.Color := $4D263B;
  WizardForm.WelcomeLabel2.Font.Color := $4D263B;
  WizardForm.FinishedHeadingLabel.Font.Color := $4D263B;
  WizardForm.FinishedLabel.Font.Color := $4D263B;
end;

procedure InitializeUninstallProgressForm();
begin
  UninstallProgressForm.Color := $FCF0F4;
  UninstallProgressForm.MainPanel.Color := $FFF8FA;
  UninstallProgressForm.PageNameLabel.Font.Color := $4D263B;
  UninstallProgressForm.PageDescriptionLabel.Font.Color := $92697D;
  UninstallProgressForm.StatusLabel.Font.Color := $4D263B;
end;
