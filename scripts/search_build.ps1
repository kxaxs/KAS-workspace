$files = Get-ChildItem 'C:\Users\kas\Desktop\android gui\unciv-work\android' -Recurse -Include '*.gradle.kts','*.gradle' -File -ErrorAction SilentlyContinue
foreach ($f in $files) {
    $m = Select-String -Pattern 'texturePacker|AbsoluteUnits|atlas|packer' -Path $f.FullName -ErrorAction SilentlyContinue
    if ($m) {
        foreach ($mm in $m) {
            Write-Host "$($f.FullName):$($mm.LineNumber) $($mm.Line.Trim())"
        }
    }
}