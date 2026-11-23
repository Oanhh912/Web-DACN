$res = Invoke-RestMethod -Uri 'http://localhost:8080/api/books' -Method Get
Write-Host "Total books: $($res.books.Count)"
$under100 = $res.books | Where-Object { $_.price -le 100000 }
Write-Host "Books <= 100k: $($under100.Count)"
foreach ($b in $under100) {
    Write-Host " - $($b.title) : $($b.price)đ (Bestseller: $($b.isBestseller))"
}
$bestsellers = $res.books | Where-Object { $_.isBestseller -eq $true }
Write-Host "`nBestsellers: $($bestsellers.Count)"
foreach ($b in $bestsellers) {
    Write-Host " * $($b.title) : $($b.price)đ"
}
