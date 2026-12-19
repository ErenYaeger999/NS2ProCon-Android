[CmdletBinding()]
param([string]$OutputDirectory = (Join-Path $PSScriptRoot '..\work'))
$ErrorActionPreference = 'Stop'
$compiler = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
$notices = Join-Path $PSScriptRoot '..\app\src\main\assets\Setup-NOTICES.txt'
$source = Join-Path $PSScriptRoot 'AndroidHelper.cs'
$package = Join-Path $PSScriptRoot '..\app\build\generated\setupAssets\shizuku.apk'
if (!(Test-Path -LiteralPath $package)) { throw 'Run :app:prepareSetup first.' }
if ((Get-FileHash -LiteralPath $package).Hash -ne '6E273AB0E991C4E79BC8B1BBB9B9DD739CCAC1A8712A541A214078886B7B790F') { throw 'Unverified Shizuku package.' }
$dir = New-Item -ItemType Directory -Force -Path $OutputDirectory
$program = Join-Path $dir.FullName 'NS2ProCon-Android-Helper.exe'
& $compiler /nologo /target:winexe /platform:anycpu /optimize+ /codepage:65001 /reference:System.IO.Compression.dll /reference:System.IO.Compression.FileSystem.dll /reference:System.Windows.Forms.dll /reference:System.Drawing.dll "/resource:$package,shizuku.apk" "/resource:$notices,Setup-NOTICES.txt" "/out:$program" $source
if ($LASTEXITCODE -ne 0) { throw 'Windows helper failed to build.' }
Get-FileHash -LiteralPath $program
