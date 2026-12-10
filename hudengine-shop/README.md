# Shop V1 — GameLifeHUD

Shop chạy trong cùng JAR và cùng resource pack với HUD, Dialog Engine và KongHealthBar.

**Cần cài Vault và một Economy provider** (ví dụ EssentialsX Economy) để giao dịch. Không bắt buộc lúc build; nếu thiếu, UI vẫn có thể mở nhưng nút mua/bán từ chối giao dịch.

Lệnh: `/shop`, `/shop <id>`, `/shop list`, `/shop edit`, `/shop create <id>`, `/shop reload`.

Chỉnh dữ liệu: `plugins/GamelifeHUD/shops/*.yml`. Tệp `general.yml` được tạo lần đầu, không ghi đè chỉnh sửa. Vật phẩm V1 là Vanilla, giao dịch một chiều có thể tắt bằng giá 0. Các giá đều phải hữu hạn, không âm; mua bán số lượng x1, x10 hoặc x64.

Drawn Dialog: `plugins/GamelifeHUD/drawn/gamelifeshop/main/dialog.yml`, mở Studio bằng `/de edit gamelifeshop:main` hoặc `/shop edit`. Bản V1 đi kèm trang `dialogs.json` prebuilt tối giản để sử dụng được ngay, dùng các placeholder `{shop_*}` và sự kiện click `[gshop] ...`; thiết kế lại trong Studio sẽ tạo đồ họa pack riêng cho Dialog này và GameLifeHUD sẽ gộp chung. Tránh xóa các nút action hoặc đổi placeholder khi sửa Studio.

Các giao dịch được kiểm tra quyền, giá, tiền, chỗ trống và vật phẩm trên server; kiểm tra chống click trùng và có thử rollback khi Economy không nhận giao dịch. Economy API của bên thứ ba không bảo đảm giao dịch hai hệ thống là atomic, vì vậy cần chạy thử trên server staging trước khi bật cho người chơi thực.

Không dùng Inventory GUI, GLCanvas, DialogEngine.jar riêng hay resource pack thứ hai.
