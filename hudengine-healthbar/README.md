# KongHealthBar tích hợp trong GameLifeHUD

Nguồn: https://github.com/baobao1232/KongHealthBar

- Chạy chung một JavaPlugin với GameLifeHUD, không cài GamelifeHealthBar.jar.
- Thanh máu dạng TextDisplay hiển thị khi đánh hoặc nhìn mục tiêu.
- Chỉnh offset/scale theo MythicMobs bằng config `kong-healthbar.mythicmobs.settings`.
- Texture/bitmap font tự tạo hoặc dùng ảnh `plugins/GamelifeHUD/healthbar/healthbar.png`.
- Cả HUD, Dialog Engine và KongHealthBar được biên dịch thành **một** pack `build/HUDEngine.zip`.
- `/ghb reload` dùng chung cơ chế reload của GameLifeHUD.
- Tắt `kong-healthbar.enabled` để khôi phục hệ thống `mob-bars` cũ.
- Module này không cài HTTP host và không gửi một resource pack thứ hai.
- Chức năng ResourcePackManager độc lập trong repo gốc được thay bằng PackDelivery của GameLifeHUD.
