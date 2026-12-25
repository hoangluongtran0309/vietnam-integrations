# Đóng góp

Cảm ơn bạn! Issue và PR bằng tiếng Việt hoặc tiếng Anh đều được.

## Build

```bash
./mvnw verify
./mvnw -Pcoverage verify   # thêm báo cáo gộp: coverage-report/target/site/jacoco-aggregate/index.html
```

Lỗ hổng bảo mật: báo kín theo [SECURITY.md](SECURITY.md), không mở issue công khai.

## Quy trình PR

Nhánh `main` được bảo vệ bằng ruleset `protect-main`, nên không push thẳng lên `main` được:

1. Tạo branch từ `main`, commit, push, mở PR.
2. CI phải xanh: check `build (17)` và `build (21)` là bắt buộc.
   CodeRabbit sẽ tự review PR; nên xử lý hoặc trả lời các comment của nó trước khi merge.
3. Merge bằng **Squash and merge** hoặc **Rebase and merge**. `main` yêu cầu lịch sử tuyến tính nên không dùng được merge commit.

Ruleset cũng chặn force push và xóa `main`. Repository admin được bypass để xử lý trường hợp khẩn cấp.

> Maintainer: nếu đổi tên job hoặc matrix Java trong `.github/workflows/ci.yml`, phải cập nhật danh sách
> required status checks của ruleset, nếu không mọi PR sẽ bị treo chờ check không bao giờ chạy.

## Quy tắc

- Định danh trong code bằng tiếng Anh; docs ưu tiên tiếng Việt.
- Core module không import `org.springframework.*`.
- Mọi `@Bean` trong starter phải `@ConditionalOnMissingBean` và có test bằng `ApplicationContextRunner`.
- Test gọi HTTP dùng WireMock, không gọi API thật trong CI.
- Không commit credential, kể cả sandbox.
- `./mvnw verify` báo lỗi khi public API không còn tương thích với bản phát hành trước. Nếu cố ý phá vỡ, ghi vào
  `CHANGELOG.md` và khai báo trong `<excludes>` của `japicmp-maven-plugin` ở `pom.xml` để reviewer thấy rõ.

## Đóng góp được hoan nghênh nhất

- **Test vector VietQR** từ app ngân hàng thật (che số tài khoản nếu cần — có thể dùng tài khoản test).
  Quy trình và định dạng: [docs/vietqr/test-vectors.md](docs/vietqr/test-vectors.md).
- **Kết quả quét QR** bằng app ngân hàng của bạn: [docs/vietqr/manual-verification.md](docs/vietqr/manual-verification.md).
- **Adapter hóa đơn điện tử**: tạo module `vietnam-einvoice-provider-<tên>`, implement `EInvoiceProvider`.
