#Requires -Version 5.1
<#
.SYNOPSIS
Loads the Standard Treatment Guideline (diagnoses and their medicines) and the allergy list into an organisation.

.DESCRIPTION
Import-only: this does not stop, restart or update the backend and does not touch the database
directly. It signs in as an organisation administrator and uploads the two spreadsheets through the
same API as Clinical Services -> Medicines & allergies, so every check and audit entry applies.

 - The guideline links each diagnosis to its medicines. Only Product Catalogue products can be
   linked; a medicine the catalogue doesn't have yet is kept on the review list.
 - The allergy list is loaded by code and name.

Safe to run again: links are never duplicated, decisions made on the review list are kept, and
lines that didn't match before are matched again. So after loading the Product Catalogue, run it
once more to link the rest.

.EXAMPLE
Double-click Import-ReferenceData.cmd, or:
powershell -NoProfile -ExecutionPolicy Bypass -File .\Import-ReferenceData.ps1 -BaseUrl http://localhost:8086 -TenantSlug city-of-tshwane
#>
[CmdletBinding()]
param(
    [string]$BaseUrl,
    [string]$TenantSlug,
    [string]$AdminEmail,
    [Security.SecureString]$AdminPassword,
    [string]$GuidelinePath,
    [string]$AllergiesPath,
    [switch]$SkipGuideline,
    [switch]$SkipAllergies
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$PackageDirectory = $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($PackageDirectory) -and -not [string]::IsNullOrWhiteSpace($PSCommandPath)) {
    $PackageDirectory = Split-Path -Parent $PSCommandPath
}
if ([string]::IsNullOrWhiteSpace($PackageDirectory)) {
    throw 'Cannot find the package folder. Run the saved .ps1 file (or the .cmd beside it); do not paste the script into a console.'
}
if ([string]::IsNullOrWhiteSpace($GuidelinePath)) {
    $GuidelinePath = Join-Path $PackageDirectory 'Standard Treatment Guideline medication linked to Diagnosis.xlsx'
}
if ([string]::IsNullOrWhiteSpace($AllergiesPath)) {
    $AllergiesPath = Join-Path $PackageDirectory 'allergies.csv'
}

function Ask([string]$Prompt, [string]$Default) {
    $answer = Read-Host ('{0} [{1}]' -f $Prompt, $Default)
    if ([string]::IsNullOrWhiteSpace($answer)) { return $Default }
    return $answer.Trim()
}

if ([string]::IsNullOrWhiteSpace($BaseUrl)) { $BaseUrl = Ask 'Backend address' 'http://localhost:8086' }
if ([string]::IsNullOrWhiteSpace($TenantSlug)) { $TenantSlug = Ask 'Organisation (tenant) slug' 'city-of-tshwane' }
if ([string]::IsNullOrWhiteSpace($AdminEmail)) { $AdminEmail = Read-Host 'Organisation administrator email' }
if ($null -eq $AdminPassword) { $AdminPassword = Read-Host 'Password' -AsSecureString }
$BaseUrl = $BaseUrl.TrimEnd('/')

if (-not $SkipGuideline -and -not (Test-Path -LiteralPath $GuidelinePath -PathType Leaf)) {
    throw ('Guideline spreadsheet not found: {0}. Extract the whole ZIP into one folder.' -f $GuidelinePath)
}
if (-not $SkipAllergies -and -not (Test-Path -LiteralPath $AllergiesPath -PathType Leaf)) {
    throw ('Allergy list not found: {0}. Extract the whole ZIP into one folder.' -f $AllergiesPath)
}

Add-Type -AssemblyName System.Net.Http
$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromMinutes(10)
$client.DefaultRequestHeaders.Add('X-Tenant-ID', $TenantSlug)

function Read-Body($response) {
    $text = $response.Content.ReadAsStringAsync().Result
    $json = $null
    try { $json = $text | ConvertFrom-Json } catch { }
    return [pscustomobject]@{ Status = [int]$response.StatusCode; Json = $json; Text = $text }
}

function Send-Json([string]$Method, [string]$Path, $Body) {
    $request = New-Object System.Net.Http.HttpRequestMessage ([System.Net.Http.HttpMethod]::new($Method)), ($BaseUrl + $Path)
    if ($null -ne $Body) {
        $request.Content = New-Object System.Net.Http.StringContent (($Body | ConvertTo-Json -Depth 6), [Text.Encoding]::UTF8, 'application/json')
    }
    return Read-Body ($client.SendAsync($request).Result)
}

function Send-File([string]$Path, [string]$File) {
    $content = New-Object System.Net.Http.MultipartFormDataContent
    $bytes = [IO.File]::ReadAllBytes($File)
    $part = New-Object System.Net.Http.ByteArrayContent (, $bytes)
    $content.Add($part, 'file', [IO.Path]::GetFileName($File))
    return Read-Body ($client.PostAsync($BaseUrl + $Path, $content).Result)
}

function Fail([string]$Message) {
    Write-Host ''
    Write-Host ('FAILED: {0}' -f $Message) -ForegroundColor Red
    exit 1
}

# --- Sign in -----------------------------------------------------------------
Write-Host ('Signing in to {0} ({1}) as {2}...' -f $BaseUrl, $TenantSlug, $AdminEmail)
$plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($AdminPassword))
try {
    $login = Send-Json 'POST' '/api/v1/auth/login' @{ email = $AdminEmail; password = $plain }
} catch {
    Fail ('The backend at {0} did not answer: {1}' -f $BaseUrl, $_.Exception.Message)
} finally {
    $plain = $null
}
if ($login.Status -ne 200 -or $null -eq $login.Json -or -not ($login.Json.PSObject.Properties.Name -contains 'accessToken') -or [string]::IsNullOrWhiteSpace($login.Json.accessToken)) {
    $why = if ($login.Json -and $login.Json.PSObject.Properties.Name -contains 'message') { $login.Json.message } else { $login.Text }
    Fail ('Sign-in was refused ({0}): {1}. An account that needs multi-factor sign-in or single sign-on can''t be used here; use an administrator with a password.' -f $login.Status, $why)
}
$client.DefaultRequestHeaders.Authorization = New-Object System.Net.Http.Headers.AuthenticationHeaderValue ('Bearer', $login.Json.accessToken)
Write-Host 'Signed in.' -ForegroundColor Green

# --- Is the Product Catalogue loaded? -----------------------------------------
$probe = Send-Json 'GET' '/api/v1/reference/manage/icd10/products?q=paracetamol' $null
if ($probe.Status -eq 403) { Fail 'This account may not change the medicine and allergy lists. Use an organisation administrator.' }
if ($probe.Status -ne 200) { Fail ('The backend refused the request ({0}). Is it updated to the version with Medicines & allergies?' -f $probe.Status) }
$catalogueEmpty = @($probe.Json).Count -eq 0
if ($catalogueEmpty) {
    Write-Host ''
    Write-Host 'Note: the Product Catalogue has no paracetamol, so it looks empty. The guideline is stored in full,' -ForegroundColor Yellow
    Write-Host 'but its medicines can only be linked to catalogue products. Load the Product Catalogue, then run this again.' -ForegroundColor Yellow
}

# --- The treatment guideline ---------------------------------------------------
if (-not $SkipGuideline) {
    Write-Host ''
    Write-Host ('Importing the treatment guideline: {0}' -f [IO.Path]::GetFileName($GuidelinePath))
    $g = Send-File '/api/v1/reference/manage/icd10/guideline-import' $GuidelinePath
    if ($g.Status -ne 200) { Fail ('The guideline was not imported ({0}): {1}' -f $g.Status, $(if ($g.Json) { $g.Json.message } else { $g.Text })) }
    $s = $g.Json
    Write-Host ('  {0} diagnoses read ({1} new diagnoses, {2} new conditions)' -f $s.rows, $s.diagnosesAdded, $s.conditionsAdded)
    Write-Host ('  {0} medicine lines: {1} linked, {2} close matches to confirm, {3} not in the catalogue, {4} ignored' -f $s.medicineLines, $s.linked, $s.suggested, $s.unmatched, $s.ignored)
    Write-Host ('  {0} new links; {1} earlier decisions kept' -f $s.linksAdded, $s.keptDecisions)

    $check = Send-Json 'GET' '/api/v1/reference/manage/icd10/diagnoses?q=gonococcal%20conjunctivitis' $null
    $gono = @($check.Json.items) | Where-Object { $_.name -eq 'Gonococcal Conjunctivitis' } | Select-Object -First 1
    if ($null -eq $gono) { Fail 'Gonococcal Conjunctivitis is missing after the import.' }
    Write-Host ('  Check: Gonococcal Conjunctivitis ({0}) has {1} linked medicines.' -f $gono.conditionName, $gono.medicines)
    if (-not $catalogueEmpty -and $gono.medicines -lt 1) { Fail 'Gonococcal Conjunctivitis has no linked medicines although the catalogue is loaded.' }
}

# --- Allergies -------------------------------------------------------------------
if (-not $SkipAllergies) {
    Write-Host ''
    Write-Host ('Importing the allergy list: {0}' -f [IO.Path]::GetFileName($AllergiesPath))
    $a = Send-File '/api/v1/reference/manage/allergies/import' $AllergiesPath
    if ($a.Status -ne 200) { Fail ('The allergies were not imported ({0}): {1}' -f $a.Status, $(if ($a.Json) { $a.Json.message } else { $a.Text })) }
    $r = $a.Json
    Write-Host ('  {0} rows: {1} added, {2} renamed, {3} already there, {4} skipped' -f $r.rows, $r.added, $r.updated, $r.unchanged, $r.skipped)
    $pen = Send-Json 'GET' '/api/v1/reference/manage/allergies?q=J01C&size=5' $null
    $j01c = @($pen.Json.items) | Where-Object { $_.code -eq 'J01C' } | Select-Object -First 1
    if ($null -eq $j01c) { Fail 'Allergy J01C (penicillins) is missing after the import.' }
    Write-Host ('  Check: J01C {0} covers {1} catalogue medicines.' -f $j01c.name, $j01c.medicines)
}

Write-Host ''
Write-Host 'Done. Review the remaining lines on Clinical Services -> Medicines & allergies -> Link medicine -> Guideline lines to review.' -ForegroundColor Green
exit 0
