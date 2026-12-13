# Chess 2.0

Aynı yerel ağdaki oyuncuların bir sunucuya bağlanıp hesap açtığı, lobide buluştuğu ve eş zamanlı satranç oynadığı Java masaüstü uygulaması.

## Gereksinimler

- JDK 21. Maven kurmanıza gerek yok, `mvnw.cmd` ilk çalıştırmada kendisi indirir.

## Çalıştırma

Komutları proje klasöründe çalıştırın (`cd C:\...\lan-chess`). PowerShell'de başına `.\` koymak gerekir.

Sunucu (bir bilgisayarda):

```
.\mvnw.cmd -pl server -am install -DskipTests
.\mvnw.cmd -f server\pom.xml exec:java
```

Client (her oyuncunun bilgisayarında):

```
.\mvnw.cmd -f client\pom.xml javafx:run
```

Client açılınca yerel ağdaki sunucuları kendisi arar. Listeden sunucuyu seçip **Bağlan**'a basın. Sunucu listede yoksa **Adresi elle gir** ile IP adresini yazın. Son bağlanılan sunucu bir sonraki açılışta kısayol olarak görünür.

Sunucu TCP **5555** (oyun) ve UDP **5556** (sunucu bulma) portlarını kullanır. Windows Güvenlik Duvarı ilk açılışta izin isterse **Özel ağlar** için izin verin.

Ayarlar, sunucunun başlatıldığı klasöre konacak bir `server.properties` ile değiştirilebilir: `port`, `discoveryPort`, `dbPath`, `eloRange` (varsayılan 200), `disconnectGraceSec` (30), `awaySec` (300).

## Testler

```
.\mvnw.cmd test
```

## Yapı

| Modül | İçerik |
|---|---|
| `common` | Mesaj protokolü (satır başına bir JSON), ortak modeller |
| `server` | TCP sunucusu, tek thread'li olay döngüsü, servisler (auth, lobi, eşleştirme, oyun, profil), SQLite |
| `client` | JavaFX arayüzü |

## Kurallar özeti

- **Hesap:** Kullanıcı adı büyük/küçük harfe duyarsız şekilde benzersizdir. Şifre en az 8 karakterdir. Kayıtta tek seferlik bir kurtarma kodu verilir. Aynı hesapla aynı anda ikinci kez giriş yapılamaz.
- **Statüler:** Aktif, Uzakta (5 dk hareketsiz), Rakip bekliyor, Oyunda, Offline.
- **Elo:** Klasik FIDE Elo kullanılır. K değeri ilk 30 rated oyunda 40, sonra 20, 2400 ve üstünde 10'dur. Herkes gizli 1200 ile başlar. Elo, 5 kararlı (beraberlik olmayan) rated oyundan sonra görünür hale gelir. Unvanlar Acemi'den Grandmaster'a kadar uzanır.
- **Davet uygunluğu:** İki ranked oyuncu arasında elo farkı en fazla ±200 olabilir. Unranked oyuncular herkesle oynayabilir.
- **Oyun sonu:** Mat, pat, üç kez tekrar, 50 hamle kuralı ve yetersiz materyal otomatik algılanır. Süresi biten oyuncunun rakibinde mat edecek materyal yoksa sonuç beraberliktir. Bağlantısı kopan oyuncu 30 sn içinde dönmezse oyunu kaybeder.

## Arayüz

- Koyu tema, özgün Chess 2.0 logosu ve Material Design ikonları.
- Taşlar sürüklenerek ya da tıklanarak oynanır. Hamleler kayarak gelir.
- Piyon terfisinde tahtanın üstünde ikonlu bir seçim şeridi açılır. Esc ya da × ile iptal edilir.
- Oyun sırasında alınan taşlar, materyal farkı, hamle tablosu ve tahtayı çevirme seçeneği var.
- Sesler (hamle, taş alma, şah, rok, oyun başı/sonu, bildirim, az süre) uygulama içinde üretilir. Lobideki ya da oyundaki hoparlör ikonuyla kapatılabilir.

## Lisanslar ve teşekkürler

- Taş görselleri: "cburnett" seti, Colin M.L. Burnett, [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) (`client/src/main/resources/com/lanchess/client/pieces/LICENSE.txt`).
- İkonlar: [Ikonli](https://kordamp.org/ikonli/) ile Material Design Icons, Apache 2.0.
- Satranç kuralları: [chesslib](https://github.com/bhlangonijr/chesslib), Apache 2.0.
