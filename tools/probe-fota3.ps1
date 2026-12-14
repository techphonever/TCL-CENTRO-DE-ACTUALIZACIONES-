# Sonda 3: FOTA con dnum real del televisor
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

$DNUM = '676220711'
$SERIAL = '4c49296c301c'
$ANDROID_ID = 'b1846ca9f8bba7e0'

function Query([string]$reg, [string]$appPlatform, [string]$ver, [string]$dnum, [string]$didtoken) {
  $c = $REGIONS[$reg]
  $ts = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
  $rid = ([guid]::NewGuid().ToString('N'))
  $path = '/service/upmp/upgradeIncrInterface'
  $xml = @"
<?xml version="1.0" encoding="UTF-8"?>
<upgradeIncrRequest>
  <apiversion>1.0</apiversion>
  <upmptype>3</upmptype>
  <app>
    <appid>V8$appPlatform</appid>
    <increment>0</increment>
    <ver>$ver</ver>
    <verid>0</verid>
  </app>
  <parameter>
    <callid>0</callid>
    <client>
      <devmodel>TCL-CA-RTD75P-S1</devmodel>
      <didtoken>$didtoken</didtoken>
      <dnum>$dnum</dnum>
      <projectid>0</projectid>
      <systemver>14</systemver>
    </client>
    <https>true</https>
    <language>en</language>
    <region>$($c.region)</region>
    <timezone>America/Mexico_City</timezone>
  </parameter>
</upgradeIncrRequest>
"@
  $sign = Get-Md5 ($c.key + $rid + $ts + 'POST' + $path + $xml)
  $h = @{
    'HUAN-AppId' = $c.appid; 'HUAN-RequestId' = $rid; 'HUAN-Timestamp' = "$ts"; 'HUAN-Sign' = $sign
    'User-Agent' = 'TCL-SystemUpdate/1.0'; 'Accept' = 'application/xml, text/xml, */*'
  }
  try {
    $r = Invoke-WebRequest -Uri "https://$($c.host)$path" -Method Post -Body ([Text.Encoding]::UTF8.GetBytes($xml)) `
      -ContentType 'application/xml; charset=UTF-8' -Headers $h -TimeoutSec 25 -UseBasicParsing
    "### $reg / V8$appPlatform / $ver / dnum=$dnum -> HTTP $($r.StatusCode)"
    $r.Content
  } catch {
    "### $reg / V8$appPlatform / $ver / dnum=$dnum -> ERROR $($_.Exception.Message)"
  }
  "----"
}

Query 'na' 'R75PT01' 'V8-R75PT01-LF1V636' $DNUM $ANDROID_ID
Query 'na' 'R75PT01' 'V8-R75PT01-LF1V600' $DNUM $ANDROID_ID
Query 'eu' 'R75PT01' 'V8-R75PT01-LF1V600' $DNUM $ANDROID_ID
