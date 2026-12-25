# Kiến trúc

## Bố cục module

```
vietnam-bom                              BOM cho người dùng (không kế thừa parent)
vietnam-<feature>-core                   Java thuần: domain, encoder, port interfaces
vietnam-<feature>-spring-boot-starter    @AutoConfiguration + @ConfigurationProperties
vietnam-einvoice-provider-<name>         Adapter cho từng nhà cung cấp (thêm dần)
samples/demo-app                         Ứng dụng mẫu, không publish
```

Mô hình ports & adapters:

- **Domain/core**: `VietQrEncoder`, `Invoice`, `ZaloToken`… không biết tới Spring.
- **Ports**: `ZaloTokenStore`, `ZaloOAuthClient`, `ZaloOaClient`, `EInvoiceProvider`,
  `PaymentConfirmationListener` (xác nhận thanh toán VietQR, [ADR-0006](adr/0006-payment-confirmation-spi.md)),
  `ZaloWebhookDeduplicator` (chống xử lý trùng webhook, [ADR-0015](adr/0015-zalo-webhook-replay-and-duplicates.md)),
  `ZaloObserver` (metrics và trace, [ADR-0016](adr/0016-zalo-error-flags-and-observer.md)).
- **Điều phối core**: `ZaloOaRegistry` chọn bộ client theo alias/`oaId`; `ZaloWebhookRouter` tìm OA từ payload rồi
  xác thực webhook bằng credential đúng của OA đó.
- **Adapters**: `InMemoryZaloTokenStore`, `JdbcZaloTokenStore`, các HTTP client Zalo dùng
  `java.net.http.HttpClient`, `vietnam-einvoice-provider-*`.
- **Starter**: chỉ nối dây — đọc properties, tạo bean, mọi bean đều `@ConditionalOnMissingBean`. Zalo starter còn
  chuyển `ZaloObserver` sang Micrometer Observation.

## Quy ước

- Package gốc: `io.github.hoangluongtran0309.vietnam.<feature>`; auto-config ở `.<feature>.autoconfigure`.
- Prefix properties: `vietnam.vietqr`, `vietnam.zalo-oa`, `vietnam.einvoice`.
- Mọi field trong `@ConfigurationProperties` có Javadoc (sinh metadata cho IDE).
- Dependency nặng (ZXing, JDBC, Micrometer…) là `optional` và được bật bằng `@ConditionalOnClass`.
- Exception riêng cho từng module, là unchecked: `VietQrException`, `ZaloException`, `EInvoiceException`.
- Thư viện không tự gửi lại request ra ngoài. Exception cho biết có gọi lại được không và kết quả có rõ không, để ứng
  dụng quyết định ([ADR-0016](adr/0016-zalo-error-flags-and-observer.md)).
- Metrics và trace không chứa số điện thoại, user ID hay credential.
- Zalo core dùng Gson nội bộ để đọc/ghi JSON; public API không lộ type Gson hay Jackson. OA messaging và ZBS là
  hai port riêng vì dùng endpoint, quyền và vòng đời sản phẩm khác nhau.

## VietQR payload

Cấu trúc payload (bảng tag, ví dụ phân tích từng trường) nằm ở
[vietqr/README.md#cấu-trúc-payload](vietqr/README.md#cấu-trúc-payload).
Vẫn còn `TODO(v0.1): verify` với đặc tả chính thức của NAPAS (chưa được công bố công khai).
