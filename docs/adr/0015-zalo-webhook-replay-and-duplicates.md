# ADR-0015 — Chống phát lại và chống xử lý trùng webhook Zalo

**Trạng thái** — Accepted, ngày 2026-12-25.

## Bối cảnh

Chữ ký webhook Zalo bao gồm `timestamp`, nhưng thư viện chưa so giá trị này với đồng hồ. Một request hợp lệ bị bắt
được vì thế có thể phát lại bất kỳ lúc nào. Zalo cũng có thể gửi cùng một event nhiều lần, trong khi thư viện không
có chỗ để ứng dụng gắn kho chống trùng.

## Quyết định

- `ZaloWebhookVerifier` chỉ chấp nhận `timestamp` lệch không quá dung sai so với `Clock`, về trước hoặc về sau. Mặc
  định là 5 phút, bằng cửa sổ của [SDK đã đối chiếu](../zalo/sdk-crosscheck.md). Dung sai phải lớn hơn 0, nên không
  tắt được kiểm tra này.
- Chữ ký được kiểm trước `timestamp`. Lý do `TIMESTAMP_OUT_OF_TOLERANCE` vì vậy luôn nói về một request ký đúng.
- Core định nghĩa SPI `ZaloWebhookDeduplicator.handleOnce(event, handler)`. Ứng dụng lưu `event.idempotencyKey()`
  dưới ràng buộc unique, trong cùng transaction với thay đổi của handler. Handler lỗi thì khóa được rollback.
- Mặc định không chống trùng. Thư viện không lưu event và không tạo bảng, giống `PaymentReconciler` trong
  [ADR-0009](0009-payment-reference-and-reconciliation.md).
- Khóa là `oaId:event_name:msg_id`. Event không có `msg_id` dùng `timestamp` và người gửi. Event chưa hỗ trợ dùng
  SHA-256 của raw body, vì `msg_id` ở đó có thể là của tin khác, ví dụ tin được thả biểu tượng cảm xúc.

## Phương án đã cân nhắc

- **SPI chỉ ghi khóa, dạng `boolean markHandled(key)`:** đơn giản hơn, nhưng khóa được commit trước khi handler chạy
  xong. Handler lỗi thì event bị coi là đã xử lý và mất.
- **Thư viện có sẵn bản JDBC:** tiện hơn, nhưng thư viện phải chọn schema, thời hạn lưu và transaction manager thay
  ứng dụng. Demo app có bản mẫu cho PostgreSQL.
- **Nới dung sai theo header `num_retry`:** header này không được ký, nên kẻ phát lại tự thêm được.
- **Dung sai mặc định đủ dài cho mọi lần Zalo gửi lại:** ứng dụng chưa chống trùng sẽ xử lý lại request bị phát lại
  trong suốt thời gian đó.

## Hệ quả

- **Breaking:** code tự gọi verifier với payload cũ nhận `false`. CHANGELOG có hướng dẫn nâng cấp.
- Máy chủ phải đồng bộ giờ, nếu không mọi webhook sẽ bị từ chối.
- Nếu Zalo giữ `timestamp` ban đầu khi gửi lại, dung sai mặc định sẽ từ chối các lần gửi muộn hơn 5 phút. Ứng dụng
  cần nhận chúng phải tăng dung sai và có deduplicator. `TODO(v0.4)` trong `ZaloWebhookVerifier`.
- Chưa rõ Zalo có gửi lại sau HTTP 500 hay không, nên tài liệu khuyên lưu event trước khi xử lý. `TODO(v0.4)` trong
  `ZaloWebhookController`.
- [Hướng dẫn webhook](../zalo/README.md#5-webhook).
