$res = Invoke-RestMethod -Uri 'http://localhost:8080/api/bestseller?pageSize=50' -Method Get
Write-Host "Total returned in /api/bestseller: $($res.total)"
Write-Host "Books count: $($res.books.Count)"
$res.books | ForEach-Object {
    Write-Host "Rank: $($_.rank) | ID: $($_.id) | Title: $($_.title) | SoldCount: $($_.soldCount) | isBestSeller: $($_.isBestSeller)"
}
