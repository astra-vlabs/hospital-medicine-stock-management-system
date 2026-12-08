$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Split-Path $PSScriptRoot -Parent)
if (-not (Test-Path 'target/classes/org/hospital/Launcher.class') -or -not (Test-Path 'target/lib')) { throw 'Build first with: mvn clean verify' }
& java '-cp' 'target/classes;target/lib/*' org.hospital.Launcher @args
