$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$output = Join-Path $project 'out\desktop'
$compiler = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
$files = 'Microsoft.Web.WebView2.Core.dll', 'Microsoft.Web.WebView2.WinForms.dll', 'WebView2Loader.dll'
$officeSdk = Join-Path $env:ProgramFiles 'Microsoft Office\root\Office16\ADDINS\Microsoft Power Query for Excel Integrated\bin'

$sdk = $env:WEBVIEW2_SDK_DIR
if (-not $sdk -and (Test-Path -LiteralPath (Join-Path $officeSdk $files[1]))) {
    $sdk = $officeSdk
}

New-Item -ItemType Directory -Path $output -Force | Out-Null
if ($sdk) {
    foreach ($file in $files) {
        Copy-Item -LiteralPath (Join-Path $sdk $file) -Destination $output -Force
    }
} else {
    $version = '1.0.2365.46'
    $package = Join-Path $output 'webview2-sdk.zip'
    $expanded = Join-Path $output 'sdk'
    if (-not (Test-Path -LiteralPath (Join-Path $expanded 'lib\net45\Microsoft.Web.WebView2.WinForms.dll'))) {
        $uri = "https://api.nuget.org/v3-flatcontainer/microsoft.web.webview2/$version/microsoft.web.webview2.$version.nupkg"
        Invoke-WebRequest -UseBasicParsing -Uri $uri -OutFile $package
        Expand-Archive -LiteralPath $package -DestinationPath $expanded -Force
    }
    Copy-Item -LiteralPath (Join-Path $expanded "lib\net45\$($files[0])") -Destination $output -Force
    Copy-Item -LiteralPath (Join-Path $expanded "lib\net45\$($files[1])") -Destination $output -Force
    Copy-Item -LiteralPath (Join-Path $expanded "runtimes\win-x64\native\$($files[2])") -Destination $output -Force
}

$references = $files[0..1] | ForEach-Object { '/reference:' + (Join-Path $output $_) }
& $compiler /nologo /target:winexe /platform:x64 /codepage:65001 /optimize+ @references `
    ('/out:' + (Join-Path $output 'CampusDelivery.exe')) (Join-Path $PSScriptRoot 'DeliveryWindow.cs')
exit $LASTEXITCODE
