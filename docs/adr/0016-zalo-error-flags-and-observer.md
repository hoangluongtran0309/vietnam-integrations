# ADR-0016 — Cờ lỗi và SPI quan sát cho request gửi ra ngoài

**Trạng thái** — Accepted, ngày 2026-12-25.

## Bối cảnh

Khi gửi tin lỗi, ứng dụng phải đọc message của exception để biết tin có thể đã được gửi hay chưa. Ứng dụng cũng
không đo được độ trễ, tỉ lệ lỗi, số lần refresh token hay số webhook bị từ chối. Adapter phát hành hóa đơn sẽ gặp
đúng các câu hỏi này, nên cách làm cần dùng lại được.

## Quyết định

- `ZaloApiException` có hai cờ:
  - `isOutcomeUnknown()`: Zalo có thể đã thực hiện thao tác, sau timeout, mất kết nối, HTTP 5xx hoặc response không
    đọc được.
  - `isRetryable()`: gọi lại có thể thành công và không thể gửi trùng tin.
- Khi chưa rõ kết quả gửi tin, `isRetryable()` là `false`. Khi chưa rõ kết quả refresh token, cờ này là `true`, vì
  tin cần token đó chưa được gửi.
- Trong các phản hồi từ chối của Zalo, chỉ HTTP 429 và mã `-32` (vượt hạn mức gọi API) được coi là gọi lại được.
- Thư viện không tự gọi lại, kể cả khi `isRetryable()` là `true`. Quyết định này giữ nguyên từ
  [ADR-0007](0007-atomic-zalo-token-rotation.md).
- Core định nghĩa `ZaloObserver`, chỉ dùng kiểu của JDK và của core. Observer biết lúc bắt đầu, kết quả của từng
  request và lý do từ chối từng webhook.
- Exception do observer ném được ghi log rồi bỏ qua. Nếu để lọt ra sau khi gửi xong, ứng dụng sẽ tưởng tin chưa gửi
  và gửi lại.
- Starter có adapter Micrometer Observation, chỉ bật khi ứng dụng có `ObservationRegistry`. Metrics và trace dùng
  chung một nguồn.
- Tag chỉ lấy từ enum của core, nên số giá trị có giới hạn và không chứa dữ liệu người dùng. Nội dung lỗi Zalo trả về
  khi gửi tin bị bỏ khỏi exception ghi vào trace, vì có thể chứa số điện thoại hoặc user ID.

## Phương án đã cân nhắc

- **Core phụ thuộc thẳng `micrometer-observation`:** bớt một lớp, nhưng người dùng Java thuần phải kéo theo thư viện
  giám sát.
- **Observer bọc quanh request:** observer lỗi có thể khiến request chạy hai lần hoặc không chạy. Với thao tác gửi
  tin, chạy hai lần là gửi trùng.
- **Tự gọi lại khi `isRetryable()`:** ứng dụng thường đã có hàng đợi và lịch gọi lại; thêm một lớp nữa trong thư viện
  làm tăng số request khi Zalo đang quá tải.

## Hệ quả

- Adapter nhà cung cấp hóa đơn dùng lại cách này: hai cờ cùng tên trên exception, observer riêng chỉ nhận enum, và
  adapter Micrometer trong starter.
- Số lần refresh token là số `zalo.client.requests` có `operation=refresh_token`, không có metric riêng.
- Chưa rõ `-32` có phải mã duy nhất khi vượt hạn mức gọi API, kể cả với ZBS. Mã khác sẽ bị coi là không gọi lại được.
  `TODO(v0.4)` trong `ZaloApiException`.
- [Hướng dẫn xử lý lỗi](../zalo/README.md#khi-gửi-lỗi) · [Giám sát](../zalo/README.md#8-giám-sát).
