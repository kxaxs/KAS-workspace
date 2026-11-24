$files = Get-ChildItem 'C:\Users\kas\Desktop\android gui\unciv-work' -Recurse -Include '*.kt','*.gradle.kts','*.gradle' -File -ErrorAction SilentlyContinue
$n = 0
foreach ($f in $files) {
    $m = Select-String -Pattern 'AbsoluteUnits' -Path $f.FullName -ErrorAction SilentlyContinue
    if ($m) {
        foreach ($mm in $m) {
            Write-Host "$($f.FullName):$($mm.LineNumber) $($mm.Line.Trim())"
            $n++
            if ($n -gt 15) { return }
        }
    }
}
Write-Host "total matches: $n"