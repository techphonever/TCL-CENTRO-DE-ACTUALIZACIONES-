# Sonda 4: discriminacion de API + listado CDN
$ErrorActionPreference = 'Continue'
try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 } catch {}

function Get-Md5([string]$s) {
  $m = [Security.Cryptography.MD5]::Create()
  (($m.ComputeHash([Text.Encoding]::UTF8.GetBytes($s))) | ForEach-Object { $_.ToString('x2') }) -join ''
}
$REGIONS = @{
  na = @{ host = 'na-filter-upgrade.huan.tv'; appid = 'upmp-na'; key = 'dacf21ce497259eae5f65312da7d868c'; region = 'NA' }
  eu = @{ host = 'eu-filter-upgrade.huan.tv'; appid = 'upmp-eu'; key = '4b93841c48eb1af1dfbe2c82384136c9'; region = 'EU' }
}
function Query([string]$reg, [string]$appPlatform, [string]$ver, [string]$dnum, [string]$upmptype, [string]$increment) {
  $c = $REGIONS[$reg]; $ts = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds(); $rid = [guid]::NewGuid().ToString('N')
  $path = '/service/upmp/upgradeIncrInterface'
  $xml = "<?xml version=`"1.0`" encoding=`"UTF-8`"?><upgradeIncrRequest><apiversion>1.0</apiversion><upmptype>$upmptype</upmptype><app><appid>V8$appPlatform</appid><increment>$increment</increment><ver>$ver</ver><verid>0</verid></app><parameter><callid>0</callid><client><devmodel>TCL-CA-RTD75P-S1</devmodel><didtoken>00000000000000000000000000000000</didtoken><dnum>$dnum</dnum><projectid>0</projectid><systemver>14</systemver></client><https>true</https><language>en</language><region>$($c.region)</region><timezone>America/Mexico_City</timezone></parameter></upgradeIncrRequest>"
  $sign = Get-Md5 ($c.key + $rid + $ts + 'POST' + $path + $xml)
  $h = @{ 'HUAN-AppId' = $c.appid; 'HUAN-RequestId' = $rid; 'HUAN-Timestamp' = "$ts"; 'HUAN-Sign' = $sign; 'User-Agent' = 'TCL-SystemUpdate/1.0'; 'Accept' = 'application/xml, text/xml, */*' }
  try {
    $r = Invoke-WebRequest -Uri "https://$($c.host)$path" -Method Post -Body ([Text.Encoding]::UTF8.GetBytes($xml)) -ContentType 'application/xml; charset=UTF-8' -Headers $h -TimeoutSec 25 -UseBasicParsing
    "### $reg/V8$appPlatform/$ver upmptype=$upmptype incr=$increment -> $($r.StatusCode)"
    $r.Content
  } catch { "### $reg/V8$appPlatform/$ver -> ERR $($_.Exception.Message)" }
  "----"
}
function Head([string]$url) {
  try { $r = Invoke-WebRequest -Uri $url -Method Get -TimeoutSec 20 -UseBasicParsing -Headers @{'User-Agent'='Mozilla/5.0'}; "URL $url -> $($r.StatusCode) len=$($r.RawContentLength)"; ($r.Content.Substring(0,[Math]::Min(400,$r.Content.Length))) }
  catch { $code = if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode } else { 0 }; "URL $url -> ERR $code $($_.Exception.Message)" }
  "----"
}

Query 'eu' 'R51MT05' 'V8-R51MT05-LF1V600' '000000000' '3' '0'
Query 'eu' 'R51MT05' 'V8-R51MT05-LF1V600' '000000000' '1' '0'
Query 'na' 'R51MT05' 'V8-R51MT05-LF1V600' '000000000' '3' '1'

"########## CDN ##########"
Head 'https://eu-update.cedock.com/apps/resource2/V8R75PT01/'
Head 'https://eu-update.cedock.com/apps/resource2/?list-type=2&prefix=V8R75PT01/'
Head 'https://eu-update.cedock.com/apps/resource2/V8R75PT01/V8-R75PT01-LF1V636/FOTA-OTA/V8-R75PT01-LF1V636.zip'
Head 'https://faserf.github.io/TCL-Discussion-Telegram/assets/firmwares.json'
