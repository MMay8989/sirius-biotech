param(
    [int]$Port = 8080,
    [switch]$Remove
)

$ErrorActionPreference = 'Stop'
$principal = New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    Write-Error 'Run this script from an elevated PowerShell (Run as Administrator).'
    exit 1
}

$ruleName = "Sirius Biotech backend $Port"
netsh interface portproxy delete v4tov4 listenaddress=0.0.0.0 listenport=$Port 2>$null | Out-Null
Remove-NetFirewallRule -DisplayName $ruleName -ErrorAction SilentlyContinue
if ($Remove) {
    Write-Host "Wi-Fi backend forwarding removed (port $Port)."
    exit 0
}

$wslIp = ((wsl.exe hostname -I) -split '\s+' | Where-Object { $_ } | Select-Object -First 1)
if (-not $wslIp) { Write-Error 'WSL IP address not found. Start WSL/backend first.'; exit 1 }

netsh interface portproxy add v4tov4 listenaddress=0.0.0.0 listenport=$Port connectaddress=$wslIp connectport=$Port | Out-Null
New-NetFirewallRule -DisplayName $ruleName -Direction Inbound -Protocol TCP -LocalPort $Port -Action Allow -Profile Any | Out-Null

$lanIp = (Get-NetIPAddress -AddressFamily IPv4 |
    Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' -and $_.InterfaceAlias -notmatch 'WSL|vEthernet' } |
    Select-Object -First 1 -ExpandProperty IPAddress)
$network = Get-NetConnectionProfile -ErrorAction SilentlyContinue | Where-Object { $_.IPv4Connectivity -ne 'Disconnected' } | Select-Object -First 1
if ($network) { Write-Host "Windows network profile: $($network.Name) ($($network.NetworkCategory))" }
Write-Host "WSL backend: ${wslIp}:${Port}"
if ($lanIp) { Write-Host "Phone URL: http://${lanIp}:${Port}" }
Write-Host 'Phone and PC must be on the same Wi-Fi network. Check http://<PC-IP>:' + $Port + '/health from the phone.'
