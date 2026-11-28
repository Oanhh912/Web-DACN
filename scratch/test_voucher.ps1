$json = '{"code":"BTSPN35","items":[{"bookId":3,"quantity":1},{"bookId":4,"quantity":1}]}'
$res = Invoke-RestMethod -Uri 'http://localhost:8080/api/checkout/validate-voucher' -Method Post -Body $json -ContentType 'application/json'
$res | ConvertTo-Json
