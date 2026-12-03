$ErrorActionPreference = 'Stop'
$strictUtf8 = [System.Text.UTF8Encoding]::new($false, $true)
$extensions = @('.kt', '.kts', '.xml', '.md', '.yml', '.yaml', '.toml', '.properties', '.proto', '.ps1')
$failures = [System.Collections.Generic.List[string]]::new()

git ls-files | ForEach-Object {
    $path = $_
    if ($extensions -notcontains [System.IO.Path]::GetExtension($path)) { return }
    try {
        $bytes = [System.IO.File]::ReadAllBytes((Join-Path $PSScriptRoot '..' $path))
        [void]$strictUtf8.GetString($bytes)
    } catch {
        $failures.Add($path)
    }
}

if ($failures.Count -gt 0) {
    throw "Tracked source files are not valid UTF-8: $($failures -join ', ')"
}

