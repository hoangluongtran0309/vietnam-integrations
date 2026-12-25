# Chính sách bảo mật

## Phiên bản được hỗ trợ

Chỉ bản minor mới nhất nhận bản vá bảo mật, dưới dạng bản patch của minor đó.

| Phiên bản | Hỗ trợ |
|---|---|
| 0.3.x | Có |
| < 0.3 | Không |

## Báo lỗ hổng

**Không mở issue, discussion hay pull request công khai cho lỗ hổng bảo mật.**

Gửi báo cáo kín qua GitHub: [Report a vulnerability](https://github.com/hoangluongtran0309/vietnam-integrations/security/advisories/new)
(tab **Security** → **Report a vulnerability**). Chỉ người báo và maintainer đọc được nội dung.

Báo cáo nên có:

- module và phiên bản bị ảnh hưởng;
- các bước tái hiện hoặc đoạn code tối thiểu;
- tác động, ví dụ lộ token Zalo, giả mạo webhook hoặc bỏ qua xác minh chữ ký hóa đơn.

Thay token, secret, số tài khoản và dữ liệu cá nhân bằng giá trị giả trước khi gửi.

Lỗi trong dịch vụ của NAPAS, Zalo hoặc nhà cung cấp hóa đơn cần báo trực tiếp cho đơn vị đó.

## English

Only the latest minor release receives security fixes. Please report vulnerabilities privately through
[GitHub private vulnerability reporting](https://github.com/hoangluongtran0309/vietnam-integrations/security/advisories/new),
not in a public issue.
