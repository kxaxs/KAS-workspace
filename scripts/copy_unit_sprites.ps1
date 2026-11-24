$ErrorActionPreference = 'Stop'
$src = "C:\Users\kas\Desktop\android gui\unciv-work\android\Images.AbsoluteUnits\TileSets\AbsoluteUnits\UnitIcons\PlayerGodOfWar.png"
$units1 = "C:\Users\kas\Desktop\android gui\unciv-work\android\Images.AbsoluteUnits\TileSets\AbsoluteUnits\Units"
$ci = "C:\Users\kas\Desktop\android gui\unciv-work\android\Images.ConstructionIcons\UnitIcons"

Copy-Item $src "$units1\Player's God of War.png" -Force
Copy-Item $src "$units1\Player's God of War-1.png" -Force
Copy-Item $src "$units1\Player's God of War-2.png" -Force
Copy-Item $src "$ci\Player's God of War.png" -Force

Write-Output '--- Units ---'
Get-ChildItem $units1 -File | Where-Object Name -Match 'Player' | ForEach-Object { $_.Name, $_.Length }
Write-Output '--- ConstructionIcons ---'
Get-ChildItem $ci -File | Where-Object Name -Match 'Player' | ForEach-Object { $_.Name, $_.Length }