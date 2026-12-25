# Shop — GameLifeHUD

Shop dùng chung HUDEngine Dialog/Studio. Có hai phần chỉnh sửa riêng nhưng nối với cùng một menu:

- **Studio trên trình duyệt:** thiết kế giao diện Dialog — khung, tiêu đề, vị trí/kích thước các ô vật phẩm, nút và phân trang.
- **Editor trong Minecraft:** quản lý nội dung bán — thêm/thay/xóa ItemStack, tên hiển thị, giá mua và giá bán. Người chơi thường chỉ nhìn thấy Dialog đã thiết kế, không có công cụ quản trị.

## Cách thiết kế menu bằng Studio

1. Trong game chạy `/glui studio`. Console sẽ in đường dẫn tới `plugins/GamelifeHUD/studio/index.html`.
2. Mở file `index.html` bằng Chrome hoặc Edge trên máy quản trị.
3. **Nếu mở file trực tiếp (file://):** bấm **Kết nối thư mục**, chọn thư mục dữ liệu `plugins/GamelifeHUD`, mở menu **Project → Đọc menu YAML từ thư mục**, nhập `hud-shop` hoặc `shop-<id>`. Nút này đọc trực tiếp file `screens/<id>.yml` để nạp layout hiện có.
4. **Nếu mở Studio qua HTTP/HTTPS:** bấm **Kết nối host**, nhập Studio token trong `plugins/GamelifeHUD/config.yml`, rồi bấm **Đọc menu host** và chọn `hud-shop` hoặc `shop-<id>`.
5. Trên canvas, chọn các thành phần **Ô vật phẩm (ITEM_SLOT)** để di chuyển/đổi kích thước. Có thể thêm hoặc xóa ô vật phẩm.
6. Mỗi ô bán hàng phải giữ Action ID theo thứ tự liên tục: `row-0`, `row-1`, `row-2`... và phần Nội dung phải là placeholder tương ứng: `{shop_row0}`, `{shop_row1}`, `{shop_row2}`...
7. **Chế độ file://:** bấm **Lưu trang hiện tại** hoặc **Lưu tất cả** để ghi vào thư mục plugin đã chọn, sau đó vào game chạy `/glui publish`. **Chế độ HTTP/HTTPS:** bấm **Apply & Publish** để lưu menu và cập nhật resource pack.
8. Chạy `/shop reload` để Shop đọc lại số ô ITEM_SLOT và dữ liệu mới. Số ô ITEM_SLOT quyết định số sản phẩm hiển thị trên mỗi trang (tối đa 45).

**Quan trọng:** Không đổi Action ID `row-N` hoặc placeholder `{shop_rowN}` của ô bán hàng. Có thể tự do thay đổi vị trí, kích thước, màu nền, màu chữ và các thành phần trang trí khác. Mỗi shop riêng dùng màn hình `screens/shop-<id>.yml`; nếu không có màn hình riêng, shop dùng `screens/hud-shop.yml`.

## Cách quản lý vật phẩm trong game

1. Đảm bảo tài khoản có quyền `gamelifeshop.admin` (mặc định OP).
2. Chạy `/shop edit general` hoặc `/shop edit <id>`.
3. Cầm vật phẩm muốn thêm ở tay chính, mở danh sách và bấm **Thêm vật phẩm từ tay chính**.
4. Chọn sản phẩm để mở bảng chi tiết:
   - Đổi tên hiển thị.
   - Đổi giá mua; nhập `0` để tắt chiều mua.
   - Đổi giá bán; nhập `0` để tắt chiều bán.
   - Thay vật phẩm bằng món đang cầm ở tay chính.
   - Xóa sản phẩm.
5. Đổi danh mục bằng nút danh mục; dùng mũi tên để xem các trang tiếp theo. Danh sách sản phẩm được sắp theo ID để thứ tự trong Editor và Dialog nhất quán.
6. Đóng Editor. Nội dung được lưu vào `plugins/GamelifeHUD/shops/<id>.yml`; không ghi đè layout Studio.

Người chơi mở shop bằng `/shop` hoặc `/shop <id>`. Mỗi ô ITEM_SLOT hiển thị một sản phẩm theo thứ tự danh sách của danh mục đang chọn; nhấn ô để chọn sản phẩm, sau đó dùng nút MUA/BÁN và số lượng.

## Lệnh

- `/shop` — mở shop `general`.
- `/shop <id>` — mở shop theo ID.
- `/shop list` — liệt kê shop.
- `/shop edit [id]` — mở Editor quản lý nội dung trong game.
- `/shop create <id>` — tạo shop và màn hình Studio mẫu.
- `/shop reload` — tải lại catalog và số lượng ITEM_SLOT.
- `/shop economy <id> <vault|playerpoints|excellenteconomy> [currency]` — đổi nguồn tiền.

## Economy và an toàn giao dịch

Cần Vault cùng một Economy provider (ví dụ EssentialsX Economy), hoặc PlayerPoints/ExcellentEconomy tương ứng. Thiếu provider thì Dialog vẫn có thể mở nhưng giao dịch bị từ chối. Giao dịch được kiểm tra quyền, giá, số dư, chỗ trống và vật phẩm trên server; có chống click trùng và thử rollback khi Economy từ chối giao dịch. API Economy bên thứ ba không bảo đảm giao dịch hai hệ thống là atomic, vì vậy hãy thử trên server staging trước khi mở cho người chơi thực.
