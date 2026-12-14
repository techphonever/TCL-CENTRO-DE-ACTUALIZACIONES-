# Sonda del protocolo FOTA de TCL (HUAN) - solo lectura/diagnostico
$ErrorActionPreference = 'Continue'
try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 } catch {}

function Get-Md5([string]$s) {
  $m = [Security.Cryptography.MD5]::Create()
  (($m.ComputeHash([Text.Encoding]::UTF8.GetBytes($s))) | ForEach-Object { $_.ToString('x2') }) -join ''
}

function Post-Xml([string]$url, [string]$xml, [hashtable]$headers, [int]$timeout = 25) {
  try {
    $r = Invoke-WebRequest -Uri $url -Method Post -Body ([Text.Encoding]::UTF8.GetBytes($xml)) `
      -ContentType 'application/xml; charset=UTF-8' -Headers $headers -TimeoutSec $timeout -UseBasicParsing
    return [pscustomobject]@{ ok = $true; code = [int]$r.StatusCode; body = $r.Content; err = '' }
  } catch {
    $resp = $_.Exception.Response
    $body = ''
    if ($resp) { try { $sr = New-Object IO.StreamReader($resp.GetResponseStream()); $body = $sr.ReadToEnd() } catch {} }
    return [pscustomobject]@{ ok = $false; code = $(if ($resp) { [int]$resp.StatusCode } else { 0 }); body = $body; err = $_.Exception.Message }
  }
}

$REGIONS = @{
  na = @{ host = 'na-filter-upgrade.huan.tv'; appid = 'upmp-na'; key = 'dacf21ce497259eae5f65312da7d868c'; region = 'NA' }
  eu = @{ host = 'eu-filter-upgrade.huan.tv'; appid = 'upmp-eu'; key = '4b93841c48eb1af1dfbe2c82384136c9'; region = 'EU' }
  as = @{ host = 'as-filter-upgrade.huan.tv'; appid = 'upmp-as'; key = '35b8fa949e0578f41f6e751991c800aa'; region = 'AS' }
}

function Header-Proto([string]$reg, [string]$platform, [string]$ver) {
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
    <appid>V8$platform</appid>
    <increment>0</increment>
    <ver>$ver</ver>
    <verid>0</verid>
  </app>
  <parameter>
    <callid>0</callid>
    <client>
      <devmodel>TCL-CA-RTD75P-S1</devmodel>
      <didtoken>00000000000000000000000000000000</didtoken>
      <dnum>000000000</dnum>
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
    'HUAN-AppId'     = $c.appid
    'HUAN-RequestId' = $rid
    'HUAN-Timestamp' = "$ts"
    'HUAN-Sign'      = $sign
    'User-Agent'     = 'TCL-SystemUpdate/1.0'
    'Accept'         = 'application/xml, text/xml, */*'
  }
  $res = Post-Xml "https://$($c.host)$path" $xml $h
  [pscustomobject]@{ proto = 'HUAN-Header'; region = $reg; platform = $platform; ver = $ver; code = $res.code; ok = $res.ok; err = $res.err; body = $res.body }
}

function Simple-Proto([string]$reg, [string]$platform, [string]$ver) {
  $c = $REGIONS[$reg]
  $dev = "TCL-$($reg.ToUpper())-TRACKER-001"
  $t = (Get-Date).ToUniversalTime().ToString('yyyyMMddHHmmss')
  $sign = Get-Md5 "deviceid=$dev&time=$t&$($c.key)"
  $xml = @"
<?xml version="1.0" encoding="UTF-8"?>
<request>
  <action>incrUpgrade</action>
  <appid>$($c.appid)</appid>
  <deviceid>$dev</deviceid>
  <time>$t</time>
  <sign>$sign</sign>
  <version>$ver</version>
  <language>en</language>
  <region>$reg</region>
  <model>$platform</model>
</request>
"@
  $path = '/service/upmp/upgradeIncrInterface'
  $h = @{ 'User-Agent' = 'TCL-SystemUpdate/1.0'; 'Accept' = 'application/xml, text/xml, */*' }
  $res = Post-Xml "https://$($c.host)$path" $xml $h
  [pscustomobject]@{ proto = 'Simple'; region = $reg; platform = $platform; ver = $ver; code = $res.code; ok = $res.ok; err = $res.err; body = $res.body }
}

$ver = 'V8-R75PT01-LF1V636'
$results = @()
$results += Header-Proto 'na' 'R75PT01' $ver
$results += Header-Proto 'eu' 'R75PT01' $ver
$results += Simple-Proto 'na' 'R75PT01' $ver
$results += Simple-Proto 'eu' 'R75PT01' $ver

foreach ($r in $results) {
  "=================================================="
  "$($r.proto) | region=$($r.region) | platform=$($r.platform) | code=$($r.code) | ok=$($r.ok)"
  if ($r.err) { "ERR: $($r.err)" }
  if ($r.body) { $r.body.Substring(0, [Math]::Min(1500, $r.body.Length)) }
}
