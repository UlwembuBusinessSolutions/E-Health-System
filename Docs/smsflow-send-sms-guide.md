# Send a single SMS with SMSFlow

This guide documents the API flow that successfully submitted one test SMS on 24 November 2026. You can send directly to one number without first creating a contact group or a message template.

## Why the earlier request failed

The working credentials were issued by **SMSFlow**, but the original request went to **SMSPortal** at `https://rest.smsportal.com/v1/bulkmessages`. That endpoint returned `401 Unauthorized` with `InvalidCredentials`.

The same credentials authenticated successfully with SMSFlow. Use the SMSFlow endpoints below.

## Endpoints and authentication

Base URL: `https://portal.smsflow.co.za`

| Action | Method | Path | Authorization header |
| --- | --- | --- | --- |
| Obtain a token | GET | `/api/integration/authentication` | `Basic BASE64(ClientID:ClientSecret)` |
| Check balance | GET | `/api/integration/Balance` | `Bearer TOKEN` |
| Send one or more messages | POST | `/api/integration/BulkMessages` | `Bearer TOKEN` |

Authenticate first, read the `token` from the JSON response, then use that token for sending. The authentication response also includes `expiresInMinutes`; our successful test returned `120`.

## Configure visit and manual-token SMS in E-health

1. Start the updated backend so Flyway applies control migration `V13__organization_sms_settings.sql` and tenant migration `V94__visit_sms_status.sql`.
2. Sign in as an organization administrator and open **Settings > Communication > SMS**.
3. Enter the SMSFlow **Client ID** and matching **Client Secret**, turn on **Enable SMS**, and save.
4. In reception's **Manual token** flow, select **Send the token number by SMS**, enter the patient's mobile number, and generate the token.

The backend obtains the bearer token automatically and sends the generated queue token through SMSFlow. The confirmation reports whether SMSFlow accepted it, SMS is not configured, or sending could not be confirmed. An SMS failure does not prevent reception from issuing the printed token.

**Visits:** Add New Visit, Start Visit on the patient record, and completing a walk-in's registration automatically send the visit number to the patient's saved contact number, when it is a valid South African mobile number and SMS is enabled. Sending happens after the visit transaction commits. The visit records the outcome, and its confirmation shows acceptance, missing/invalid contact details, missing configuration, or failure. Reusing a visit that already has an SMS outcome does not send it again; a transfer leg does not trigger another visit message.

**Manual tokens:** Sending remains optional, controlled by reception's SMS switch. Creating a registered patient's manual token does not send a second, automatic visit SMS; the visit message is triggered when reception subsequently records the visit. A walk-in gets the manual-token message first (if selected), then a visit message once registered.

### Message templates

The backend renders these templates with the actual facility, references and facility-local date/time. Messages contain no diagnoses, patient ID numbers or clinical details. Longer messages can use multiple SMS segments.

Manual token:

```text
Welcome to Karen Park Clinic.
Your queue token: A004
25 Nov 2026, 09:30
Please keep your token and wait to be called. Thank you.
```

Visit:

```text
Welcome to Karen Park Clinic.
Visit number: VST261125-03
Queue token: A004
25 Nov 2026, 09:30
Please keep this message for your visit. Thank you.
```

The wording is maintained in `Backend/src/main/java/co/ehealth/platform/core/notification/SmsMessageTemplates.java`. No automatic retry is made after a send timeout, since SMSFlow may already have accepted the message.

Credentials belong to the current organization. The Client Secret is encrypted using the existing `ORG_SECRETS_ENCRYPTION_KEY` configuration and is never returned to the settings form. Leave the secret field blank to retain it; changing the Client ID requires the matching secret. Saving settings does not send a message or verify the credentials.

The updated email service no longer writes email bodies to `Backend/data/emails`. Existing files are not removed. Restart a running backend to load this change.

Choose either the PowerShell or cURL instructions below. Each send example submits **one real SMS** and uses account credit.

## Option 1: Windows PowerShell

Run the following steps in the same PowerShell window.

### 1. Enter your credentials and destination

The secret is entered through a hidden prompt. Use your SMSFlow Client ID and Client Secret.

```powershell
$ErrorActionPreference = 'Stop'
$baseUrl = 'https://portal.smsflow.co.za'

$clientId = Read-Host 'SMSFlow Client ID'
$clientSecret = Read-Host 'SMSFlow Client Secret' -AsSecureString
$credential = New-Object System.Management.Automation.PSCredential -ArgumentList $clientId, $clientSecret

$destination = Read-Host 'Destination with country code, digits only'
if ($destination -notmatch '^[1-9][0-9]{7,14}$') {
    throw 'Enter the international number using digits only, without spaces or a leading +.'
}
$message = 'Test SMS from SMSFlow API'
```

For a South African mobile number, replace the initial `0` with `27`. For example, `0712345678` becomes `27712345678`. Enter your intended recipient's number, and edit `$message` if needed.

### 2. Authenticate

```powershell
$pair = '{0}:{1}' -f $clientId, $credential.GetNetworkCredential().Password
$basic = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pair))

$auth = Invoke-RestMethod -Method Get -Uri "$baseUrl/api/integration/authentication" -Headers @{ Authorization = "Basic $basic" } -TimeoutSec 30

if ([string]::IsNullOrWhiteSpace($auth.token)) {
    throw 'Authentication did not return a token. Check your SMSFlow credentials.'
}
$headers = @{ Authorization = "Bearer $($auth.token)" }
Write-Output "Authenticated. Token validity: $($auth.expiresInMinutes) minutes."
```

### 3. Check your balance

This request does not send an SMS.

```powershell
$balance = Invoke-RestMethod -Method Get -Uri "$baseUrl/api/integration/Balance" -Headers $headers -TimeoutSec 30
if ($balance.errorCode -or $balance.errorMessage) {
    throw "Balance request failed: $($balance.errorCode) $($balance.errorMessage)"
}
Write-Output "Available balance: $($balance.balance)"
```

### 4. Send one message

```powershell
$payload = @{
    SendOptions = @{
        startDeliveryUtc = $null
        campaignName = 'Single SMS test'
        checkOptOuts = $true
    }
    messages = @(
        @{
            destination = $destination
            content = $message
        }
    )
} | ConvertTo-Json -Depth 6

$result = Invoke-RestMethod -Method Post -Uri "$baseUrl/api/integration/BulkMessages" -Headers $headers -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($payload)) -TimeoutSec 40

if ($result.statusCode -ne 200 -or $result.errors -or $result.sendResponse.errorReport -or $result.sendResponse.messages -ne 1) {
    $result | ConvertTo-Json -Depth 10
    throw 'The response did not confirm acceptance of one message. Inspect the response before retrying.'
}

[pscustomobject]@{
    Status = 'Accepted for sending'
    Messages = $result.sendResponse.messages
    EventId = $result.sendResponse.eventId
    MessageReferences = $result.sendResponse.messageReferences -join ', '
    Cost = $result.sendResponse.cost
    RemainingBalance = $result.sendResponse.remainingBalance
}
```

`campaignName` is a label supplied with this request. This flow does not require a separately created dashboard campaign. `startDeliveryUtc = null` requests sending without a scheduled date, and `checkOptOuts = true` enables opt-out checks.

## Option 2: cURL in Bash, WSL, or Git Bash

This example requires `curl` and `jq`. The backslash line continuations are Bash syntax; use Option 1 in PowerShell.

Run this block in Bash. It prompts for credentials and the recipient, authenticates, and submits one test message. It does not automatically retry a failed request.

```bash
(
  set -euo pipefail

  read -r -p 'SMSFlow Client ID: ' SMSFLOW_CLIENT_ID
  read -r -s -p 'SMSFlow Client Secret: ' SMSFLOW_CLIENT_SECRET
  printf '\n'
  read -r -p 'Destination with country code, digits only: ' SMSFLOW_DESTINATION
  if [[ ! "$SMSFLOW_DESTINATION" =~ ^[1-9][0-9]{7,14}$ ]]; then
    printf 'Invalid destination format.\n' >&2
    exit 1
  fi

  BASE_URL='https://portal.smsflow.co.za'
  AUTH_RESPONSE=$(curl --silent --show-error --fail --max-time 30 \
    --user "$SMSFLOW_CLIENT_ID:$SMSFLOW_CLIENT_SECRET" \
    "$BASE_URL/api/integration/authentication")
  TOKEN=$(printf '%s' "$AUTH_RESPONSE" | jq -er '.token | select(type == "string" and length > 0)')

  PAYLOAD=$(jq -n \
    --arg destination "$SMSFLOW_DESTINATION" \
    --arg content 'Test SMS from SMSFlow API' \
    '{SendOptions: {startDeliveryUtc: null, campaignName: "Single SMS test", checkOptOuts: true}, messages: [{destination: $destination, content: $content}]}')

  SEND_RESPONSE=$(curl --silent --show-error --fail --max-time 40 \
    --request POST "$BASE_URL/api/integration/BulkMessages" \
    --header "Authorization: Bearer $TOKEN" \
    --header 'Content-Type: application/json' \
    --data-binary "$PAYLOAD")

  printf '%s\n' "$SEND_RESPONSE" | jq .
  printf '%s' "$SEND_RESPONSE" | jq -e \
    '.statusCode == 200 and ((.errors // []) | length == 0) and ((.sendResponse.errorReport // []) | length == 0) and .sendResponse.messages == 1' >/dev/null
  printf 'One message accepted for sending.\n'
)
```

## Reading the response

The successful test returned `statusCode: 200`, `messages: 1`, `parts: 1`, `errors: null`, and an empty `errorReport`. Its event ID was `1558767`. The reported cost was `0.16`; this was the cost of that particular test, not a guaranteed price for future sends.

| Field | Meaning |
| --- | --- |
| `sendResponse.eventId` | Submission reference to retain for investigation |
| `sendResponse.messageReferences` | References for the individual messages |
| `sendResponse.messages` | Number of messages accepted in the submission |
| `sendResponse.cost` | Reported cost of the submission |
| `sendResponse.remainingBalance` | Account balance after the submission |
| `errors` / `sendResponse.errorReport` | Errors to inspect, even when the HTTP request succeeds |

**Acceptance is not proof of handset delivery.** If the message has not arrived, check SMSFlow's sending reports using the returned references or provide those references to SMSFlow support. A timeout can also occur after a send was accepted; check its status before retrying to avoid duplicate messages.

## Troubleshooting

| Problem | What to check |
| --- | --- |
| `401` or `InvalidCredentials` during authentication | Use `portal.smsflow.co.za`, and confirm the Client ID and Client Secret are a matching SMSFlow pair. |
| Authentication works but the send is unauthorized | Use `Authorization: Bearer TOKEN` for sending. Obtain a new token if the previous one has expired. |
| HTTP or JSON validation error | Confirm the destination format, JSON structure, and message content. Read the response body. |
| Balance or opt-out error | Check the account balance and the returned error details. Keep opt-out checking enabled. |
| Accepted but not received | Investigate the delivery report using the event ID and message reference before submitting another SMS. |

## Using this for OTPs in the application

SMSFlow transports the message. Your backend must separately generate the OTP, track its expiry and verification attempts, and invalidate it after successful use. Changing the text to `Your test OTP is 123456` only sends a demonstration message; it does not implement OTP verification.

Keep the Client Secret and bearer token on the backend, using environment variables or a secret store. Do not commit them to this guide, source code, or frontend configuration. The examples prompt for credentials so this file contains no real keys.

## Official references

- [SMSFlow developer resources](https://smsflow.co.za/developer-resources/)
- [Authentication example](https://github.com/SMSFlow-ZA/smsflow-api-examples/blob/main/curl/01-authenticate.ps1)
- [Single-message send example](https://github.com/SMSFlow-ZA/smsflow-api-examples/blob/main/curl/02-send-sms.ps1)
- [Balance example](https://github.com/SMSFlow-ZA/smsflow-api-examples/blob/main/curl/03-check-balance.ps1)
