# Album Finder cho Soulseek

Tìm **album chứa một bài hát** để tải trên Soulseek/Seeker (người dùng Soulseek thường chia sẻ theo thư mục album), và **tự tải các album từ lịch sử nghe** của bạn.

Có hai bản dùng chung một giao diện (`index.html`):

| | PWA (web app) | App Android |
| --- | --- | --- |
| Tìm album theo tên bài / nghệ sĩ, xem tracklist | ✓ | ✓ |
| Chia sẻ từ YouTube Music / Spotify / Shazam sang | ✓ | ✓ |
| Tab **Lịch sử nghe**: lấy bài nghe nhiều + bài thả tim từ ListenBrainz (hoặc Last.fm Pro) → danh sách album cần tải | ✓ | ✓ |
| Bấm Seeker để mở sẵn ô tìm | qua menu Chia sẻ | mở thẳng |
| Bong bóng nổi trên mọi app, kiểu Messenger | | ✓ |
| **Tự tải**: tự mở Seeker, bấm tìm, chọn thư mục, bấm Download Folder | | ✓ |

PWA: <https://akichiro.github.io/album-finder/>

## Chuẩn bị lịch sử nghe (ListenBrainz, miễn phí)

1. Tạo tài khoản [ListenBrainz](https://listenbrainz.org) (đăng nhập bằng tài khoản MusicBrainz, miễn phí).
2. Cài app [Pano Scrobbler](https://play.google.com/store/apps/details?id=com.arn.scrobble), thêm tài khoản ListenBrainz (dán *User token* lấy ở listenbrainz.org → Settings), cấp quyền đọc thông báo, bật cho YouTube Music và Spotify.
3. Trong Album Finder → tab **Lịch sử nghe** → chọn **ListenBrainz**, nhập tên người dùng (không cần API key), chọn "nghe ít nhất N lần trong khoảng …", tick "bài đã thả tim", bấm **Quét lịch sử**.

7/30/90 ngày được đếm trực tiếp từ lịch sử nghe (cập nhật tức thì); 6/12 tháng và toàn bộ dùng thống kê ListenBrainz tính mỗi ngày.

**Last.fm** vẫn dùng được nếu bạn có tài khoản **Pro**: từ 1/12/2026 Last.fm chỉ cho tài khoản Pro tạo và dùng API key.

App tìm album gốc của từng bài qua MusicBrainz (ưu tiên Album → EP → Single, bỏ bản live/remix/bootleg), gộp các bài cùng album, và nhớ album nào đã tải.

## App Android: tự tải bằng Seeker

App dùng quyền **Trợ năng (Accessibility)** để điều khiển [Seeker](https://github.com/jackBonadies/SeekerAndroid) như người dùng thật: gửi câu tìm sang Seeker → bấm Search → chờ kết quả → đọc danh sách → chọn thư mục tốt nhất → bấm **Download Folder**. Các phần tử được tìm theo view ID trong mã nguồn mở của Seeker, không theo toạ độ màn hình.

Thư mục được chọn theo: tên thư mục khớp tên album (kể cả tên Nhật/Latin) → FLAC (nếu bật ưu tiên) → còn slot tải ngay → tốc độ cao; thư mục thiếu nhiều bài bị trừ điểm. Mỗi album thử tối đa 3 câu tìm (nghệ sĩ + album, tên Latin, chỉ tên album).

### Cài đặt

1. Cài APK (cho phép cài từ nguồn không xác định).
2. Android 13 trở lên: **Cài đặt → Ứng dụng → Album Finder → ⋮ → Cho phép cài đặt bị hạn chế** (nếu không, công tắc Trợ năng sẽ bị mờ).
3. **Cài đặt → Trợ năng → Album Finder – tự tải bằng Seeker → Bật.** Dịch vụ chỉ xem và bấm trong Seeker, chỉ chạy khi bạn bấm Tự tải.
4. Seeker phải đã đăng nhập và đã chọn thư mục tải về.

### Bong bóng nổi (kiểu Messenger)

Bấm **Bong bóng** ở đầu app (lần đầu cần cho phép *Hiển thị trên các ứng dụng khác*). Album Finder thu thành một hình tròn nổi trên mọi app:

- chạm để mở khung Album Finder gọn, chạm ra ngoài hoặc bấm Back để thu lại;
- kéo đi đâu cũng được, thả ra tự hít vào mép màn hình; kéo vào dấu × ở dưới để tắt;
- chia sẻ bài từ YouTube Music/Spotify sang Album Finder sẽ mở thẳng trong bong bóng;
- khi bấm Tự tải, khung tự thu lại để Seeker hiện ra, bong bóng hiện tiến độ (3/12…), xong thì tự mở lại kết quả.

### Chạy

Tab **Lịch sử nghe** → **Quét lịch sử** → bỏ chọn album không muốn → bật **Chạy thử** lần đầu để xem app chọn thư mục nào (xem **Nhật ký**) → tắt Chạy thử → **Tự tải**. Trong lúc chạy đừng chạm màn hình; nút **■ Dừng** nổi ở dưới màn hình để dừng. Xong, app tự quay lại và đánh dấu các album đã tải.

Nếu Seeker cập nhật giao diện và app bấm sai: bấm **Copy nhật ký**, nhật ký có danh sách view ID đang thấy trên màn hình để sửa nhanh.

### Build

```bash
cd android
./gradlew assembleRelease        # APK: app/build/outputs/apk/release/
./gradlew test                   # unit test cho bộ chọn thư mục (Scorer)
```

Cần Android SDK 35. Ký bản release bằng `android/keystore.properties` (không commit):

```properties
storeFile=albumfinder.jks
storePassword=…
keyAlias=albumfinder
keyPassword=…
```

## Cấu trúc

| Đường dẫn | Vai trò |
| --- | --- |
| `index.html` | Toàn bộ giao diện và logic web (tìm album, lịch sử ListenBrainz/Last.fm, điều khiển tự tải) |
| `manifest.webmanifest`, `sw.js`, `icons/` | PWA: cài lên màn hình chính, nhận chia sẻ, mở offline |
| `android/` | App Kotlin: WebView chạy `index.html` + cầu nối `window.Autopilot` (`WebBridge.kt`), `AutopilotService` (Trợ năng), `BubbleService` (bong bóng nổi), `ShareActivity` (nhận chia sẻ) |
| `android/app/src/main/java/.../Scorer.kt` | Chấm điểm thư mục kết quả Soulseek (có unit test) |

Không có backend. Dữ liệu lấy trực tiếp từ MusicBrainz, Apple Music Search API, ListenBrainz và Last.fm API; cài đặt và danh sách đã tải lưu trong bộ nhớ trình duyệt/app trên máy.
