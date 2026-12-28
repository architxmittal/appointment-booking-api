param([string]$BaseUrl = 'http://127.0.0.1:8080')
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$client = [System.Net.Http.HttpClient]::new()
$client.Timeout = [TimeSpan]::FromSeconds(15)
$messages = @()
$results = @()
try {
    $now = [DateTime]::UtcNow
    $from = [Uri]::EscapeDataString($now.ToString('o'))
    $to = [Uri]::EscapeDataString($now.AddDays(3).ToString('o'))
    $slots = Invoke-RestMethod "$BaseUrl/api/slots?from=$from&to=$to"
    if (@($slots).Count -eq 0) { throw 'No demo slots available. Start the app with the demo profile.' }
    $slotId = $slots[0].id

    $messages = @('demo-race-a', 'demo-race-b' | ForEach-Object {
        $body = @{ slotId = $slotId; customerReference = $_ } | ConvertTo-Json -Compress
        [System.Net.Http.StringContent]::new($body, [Text.Encoding]::UTF8, 'application/json')
    })
    $requests = @($messages | ForEach-Object { $client.PostAsync("$BaseUrl/api/bookings", $_) })
    $results = @($requests | ForEach-Object { $_.GetAwaiter().GetResult() })
    $statuses = @()
    foreach ($response in $results) {
        $status = [int]$response.StatusCode
        $statuses += $status
        $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        Write-Output "HTTP $status $body"
        if ($status -eq 201) {
            $id = ($body | ConvertFrom-Json).id
            Invoke-RestMethod -Method Post "$BaseUrl/api/bookings/$id/cancel" | Out-Null
        }
    }
    if (($statuses | Sort-Object) -join ',' -ne '201,409') {
        throw "Expected one 201 and one 409. Received $($statuses -join ', ')."
    }
    Write-Output 'Verified one booking and one conflict. Cancelled the demo booking so you can run this again.'
} finally {
    foreach ($response in $results) { $response.Dispose() }
    foreach ($message in $messages) { $message.Dispose() }
    $client.Dispose()
}

