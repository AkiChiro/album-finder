# Album Finder cho Soulseek

App Android (PWA) giúp tìm **album chứa một bài hát** để tải trên Soulseek/Seeker, vì người dùng Soulseek thường chia sẻ nhạc theo thư mục album.

- Nhập tên bài hát (+ nghệ sĩ) → danh sách album/EP/single có bài đó, số thứ tự bài, tracklist từng phiên bản.
- Nút **Seeker** mở menu Chia sẻ của Android → chọn "Search Here" (Seeker) là có sẵn câu tìm "Nghệ sĩ Album".
- Đang nghe trên YouTube Music / YouTube / Spotify / Shazam → **Chia sẻ → Album Finder**, app tự đọc tên bài và nghệ sĩ.
- Nguồn dữ liệu: [MusicBrainz](https://musicbrainz.org) (chi tiết, có tên gốc tiếng Nhật) và Apple Music Search API (romaji/tiếng Anh, xếp theo độ phổ biến).

## Cài lên điện thoại

1. Mở trang GitHub Pages của repo bằng Chrome trên Android.
2. Bấm nút **Cài app** trên đầu trang, hoặc menu ⋮ → **Cài đặt ứng dụng** / **Thêm vào màn hình chính**.
3. Sau khi cài, Album Finder xuất hiện trong ngăn ứng dụng và trong menu Chia sẻ.

## Cấu trúc

| File | Vai trò |
| --- | --- |
| `index.html` | Toàn bộ giao diện và logic |
| `manifest.webmanifest` | Thông tin app, icon, share target |
| `sw.js` | Service worker: lưu sẵn giao diện để mở nhanh/offline |
| `icons/` | Icon 192/512 và icon maskable |

Không có backend, không cần build. Mọi yêu cầu đi thẳng từ điện thoại tới MusicBrainz / Apple Music (cả hai đều cho phép CORS). MusicBrainz giới hạn khoảng 1 yêu cầu/giây nên mỗi lần tìm mất vài giây.
