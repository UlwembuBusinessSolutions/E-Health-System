# Seeds a tenant's pharmacy and clinical reference data through the running API:
#   1. Products: the master product list (data/master-product-list.json, read from
#      "COT-Ulwembu Master Product List_MM.xlsx") into the pharmacy catalogue,
#      stocked at the chosen pharmacy. Re-running updates instead of duplicating.
#   2. Diagnoses: ICD-10 conditions and diagnoses from the Standard Treatment
#      Guideline, each linked to its catalogue medicines, plus the allergy list
#      (reference-data/Import-ReferenceData.ps1).
#   3. Optional (-OpeningStock N): N packs of opening stock at the pharmacy for every
#      medicine linked to a diagnosis (lot OPEN-<year>), so they can be prescribed.
#
# Example:
#   .\Seed-ProductsAndDiagnoses.ps1 -BaseUrl http://localhost:8081 -TenantSlug tshwane `
#       -PharmacyCode TSH-PHARM -AdminEmail admin@example.org -PharmacistEmail pharmacist@example.org -OpeningStock 30
# Passwords are asked for (never put them on the command line or in a file).
# Needs: PowerShell 5.1+, the backend running, an organisation administrator, and a
# pharmacist (PHRM manage) assigned to the pharmacy.
param(
    [Parameter(Mandatory = $true)][string]$BaseUrl,
    [Parameter(Mandatory = $true)][string]$TenantSlug,
    [Parameter(Mandatory = $true)][string]$PharmacyCode,
    [Parameter(Mandatory = $true)][string]$AdminEmail,
    [Parameter(Mandatory = $true)][string]$PharmacistEmail,
    [Security.SecureString]$AdminPassword,
    [Security.SecureString]$PharmacistPassword,
    [int]$OpeningStock = 0,
    [switch]$SkipProducts,
    [switch]$SkipDiagnoses
)
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$here = $PSScriptRoot
$BaseUrl = $BaseUrl.TrimEnd('/')
if ($null -eq $AdminPassword) { $AdminPassword = Read-Host "Password for $AdminEmail" -AsSecureString }
if ($null -eq $PharmacistPassword) { $PharmacistPassword = Read-Host "Password for $PharmacistEmail" -AsSecureString }
function Reveal([Security.SecureString]$s) { [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)) }

function Invoke-Api([string]$Method, [string]$Path, $Body = $null, [string]$Token = $null) {
    $headers = @{ 'X-Tenant-ID' = $TenantSlug }
    if ($Token) { $headers['Authorization'] = "Bearer $Token" }
    $params = @{ Method = $Method; Uri = "$BaseUrl$Path"; Headers = $headers; ContentType = 'application/json; charset=utf-8' }
    if ($null -ne $Body) { $params['Body'] = [Text.Encoding]::UTF8.GetBytes(($Body | ConvertTo-Json -Depth 20 -Compress)) }
    try { return Invoke-RestMethod @params }
    catch {
        $detail = $_.ErrorDetails.Message
        throw "$Method $Path failed: $($_.Exception.Message) $detail"
    }
}
function Sign-In([string]$Email, [Security.SecureString]$Password) {
    $r = Invoke-Api POST '/api/v1/auth/login' @{ email = $Email; password = (Reveal $Password) }
    if (-not $r.accessToken) { throw "Sign-in for $Email did not return a session (is MFA required for this account?)." }
    return $r.accessToken
}

Write-Host "Signing in to $BaseUrl ($TenantSlug)..."
$admin = Sign-In $AdminEmail $AdminPassword
$pharmacist = Sign-In $PharmacistEmail $PharmacistPassword
$facilities = Invoke-Api GET '/api/v1/admin/facilities' $null $admin
$list = if ($facilities.items) { $facilities.items } else { $facilities }
$pharmacy = @($list | Where-Object { $_.code -eq $PharmacyCode })[0]
if (-not $pharmacy) { throw "No facility with code $PharmacyCode. Codes: $(($list | ForEach-Object { $_.code }) -join ', ')" }
Write-Host "Pharmacy: $($pharmacy.name)"

if (-not $SkipProducts) {
    Write-Host '== Products (master product list)'
    $data = Get-Content (Join-Path $here 'data\master-product-list.json') -Raw -Encoding UTF8 | ConvertFrom-Json
    $result = Invoke-Api POST '/api/v1/pharmacy/catalogue/import' @{ facilityId = $pharmacy.id; rows = $data.rows; rowNumbers = $data.rowNumbers } $pharmacist
    Write-Host ("  {0} rows: {1} created, {2} updated, {3} skipped, {4} list items added" -f @($data.rows).Count, $result.created, $result.updated, $result.skipped, $result.listItemsAdded)
    foreach ($p in @($result.problems)) { if ($p) { Write-Host "  Problem: $($p | ConvertTo-Json -Compress)" -ForegroundColor Yellow } }
}

if (-not $SkipDiagnoses) {
    Write-Host '== Diagnoses, guideline medicine links and allergies'
    & (Join-Path $here 'reference-data\Import-ReferenceData.ps1') -BaseUrl $BaseUrl -TenantSlug $TenantSlug -AdminEmail $AdminEmail -AdminPassword $AdminPassword
}

if ($OpeningStock -gt 0) {
    Write-Host "== Opening stock: $OpeningStock packs of every medicine linked to a diagnosis"
    # The linked products, read back through the app: every diagnosis and its medicines.
    $codes = New-Object System.Collections.Generic.HashSet[string]
    $page = 0
    do {
        $r = Invoke-Api GET "/api/v1/reference/manage/icd10/diagnoses?size=100&page=$page" $null $pharmacist
        foreach ($d in @($r.items | Where-Object { $_.medicines -gt 0 })) {
            $linked = Invoke-Api GET "/api/v1/reference/manage/icd10/diagnoses/$($d.id)/medicines" $null $pharmacist
            foreach ($l in @($linked.links)) { if ($l.product.active -and $l.product.code) { [void]$codes.Add($l.product.code) } }
        }
        $page++
    } while ($r.hasMore)
    if ($codes.Count -eq 0) { Write-Host '  No linked medicines found; nothing stocked.' -ForegroundColor Yellow }
    else {
        $lot = 'OPEN-' + (Get-Date).Year
        $expiry = (Get-Date).AddYears(2).ToString('yyyy-MM-dd')
        $rows = @($codes | ForEach-Object { @{ sku = $_; lot = $lot; expiry = $expiry; quantity = [string]$OpeningStock } })
        $check = Invoke-Api POST '/api/v1/pharmacy/opening-stock/validate' @{ facilityId = $pharmacy.id; rows = $rows } $pharmacist
        $good = @(); for ($i = 0; $i -lt $rows.Count; $i++) { if ($check.rows[$i].status -eq 'OK') { $good += $rows[$i] } }
        if ($good.Count -lt $rows.Count) { Write-Host "  Skipped $($rows.Count - $good.Count) (already stocked under $lot, or not stockable)." }
        if ($good.Count -gt 0) {
            try {
                $posted = Invoke-Api POST '/api/v1/pharmacy/opening-stock' @{ facilityId = $pharmacy.id; rows = $good } $pharmacist
                Write-Host "  $($posted.rowsLoaded) products, $($posted.totalUnits) packs (lot $lot, expires $expiry)."
            } catch {
                if ("$_" -match '\(409\)') { Write-Host '  Opening stock was already loaded at this pharmacy (it can only be loaded once). Skipped.' -ForegroundColor Yellow }
                else { throw }
            }
        }
    }
}
Write-Host 'Done.' -ForegroundColor Green
