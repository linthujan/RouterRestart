# Checks sign-in against your router, then restarts it only if you type y.
# Usage: .\tools\test_router.ps1 [-Address <router ip>] [-Account <name>]
param([string]$Address, [string]$Account = 'admin')
if (-not $Address) {
    # The default gateway of the connected network is the router.
    $Address = (Get-NetRoute -DestinationPrefix '0.0.0.0/0' | Sort-Object RouteMetric | Select-Object -First 1).NextHop
}
Write-Host "Router address: $Address"
$base = "http://$Address/api"
$secure = Read-Host "Router password (account: $Account)" -AsSecureString
$password = [System.Net.NetworkCredential]::new('', $secure).Password

$login = Invoke-RestMethod -Method Post -Uri "$base/loginInfo/loginWithPwd2PC?locale=en" -TimeoutSec 10 `
    -Body @{ account = $Account; pwd = $password }
# Field names only (plus code and msg), so the output is safe to share.
Write-Host "Reply fields: $($login.PSObject.Properties.Name -join ', '); code=$($login.code) msg=$($login.msg)"
if ($login.code -ne 1) { Write-Host "Sign-in failed: $($login.msg)"; exit 1 }
if (-not $login.token) { Write-Host 'No token sent; the restart will be tried without one.' }
Write-Host 'Sign-in works.'

if ((Read-Host 'Restart the router now? (y/N)') -ne 'y') { exit 0 }
# type 0 = restart. Do not change: type 1 is factory reset.
$reply = Invoke-RestMethod -Method Post -Uri "$base/system/fun?locale=en" -TimeoutSec 10 `
    -Headers @{
        authorization = $(if ($login.token) { "$($login.token)" } else { 'undefined' })
        uid = $(if ($login.userId) { "$($login.userId)" } else { 'undefined' })
        name = 'undefined'
    } -Body @{ type = '0' }
Write-Host "Router replied: code=$($reply.code) $($reply.msg)"
