$ErrorActionPreference = 'Stop'
$apk = 'C:\Users\kas\Desktop\android gui\downloads\Unciv-custom-debug.apk'
$tmp = 'E:\Temp\opencode\apk_check'
Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $tmp | Out-Null
Push-Location $tmp
& 'C:\Program Files\Java\jdk-17\bin\jar.exe' xf $apk assets/AbsoluteUnits.atlas assets/ConstructionIcons.atlas
Pop-Location
Write-Output '--- AbsoluteUnits.atlas ---'
Select-String -Pattern "Player" -Path "$tmp\assets\AbsoluteUnits.atlas" -ErrorAction SilentlyContinue | Select-Object -First 5 | ForEach-Object { $_.Line.Trim() }
Write-Output '--- ConstructionIcons.atlas ---'
Select-String -Pattern "Player" -Path "$tmp\assets\ConstructionIcons.atlas" -ErrorAction SilentlyContinue | Select-Object -First 3 | ForEach-Object { $_.Line.Trim() }
Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue