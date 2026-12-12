# Mốc 1 — Agent PIM chỉ đọc theo SKU

**Phạm vi.** Đồ án 1 nhận câu hỏi tiếng Việt về một SKU. Model chỉ trích mã SKU được viết trong câu hỏi. Adapter gửi một yêu cầu GET theo SKU sang Catalog, đọc breadcrumb từ Taxonomy rồi định dạng câu trả lời từ các trường PIM cung cấp. Dữ liệu Catalog/Taxonomy không đi vào prompt của model. Bộ fixture H2 có SKU thường, SKU ngoài danh sách demo ban đầu, SKU chưa publish và SKU có market mask.

## 1. Hợp đồng và hành vi

- `GET /api/v1/catalog/published-skus?sku=...` đọc đúng SKU bằng repository. API trả 404 nếu SKU vắng, 400 nếu đầu vào không hợp lệ, 200 với `NOT_PUBLISHED` và các trường sản phẩm rỗng khi SKU tồn tại nhưng chưa thể hiển thị. Phần thông tin sản phẩm đã publish lấy từ snapshot. Taxonomy phản ánh danh mục hiện tại.
- PIM kiểm tra snapshot membership, trạng thái family và SKU, hold, market/channel restriction, bundle suspension, embargo và street date trước khi trả dữ liệu. SKU legacy còn `SKU_DRAFT` chỉ đi qua nếu đã nằm trong published snapshot và qua các kiểm tra hiện hành khác.
- `POST /api/v1/agent/pim/chat` nhận `{"prompt":"..."}`. Model trích SKU, controller xác nhận chuỗi được nêu trong câu hỏi và gọi tool đọc. Khi một phần dữ liệu vắng hoặc upstream lỗi, mã trạng thái và câu trả lời thể hiện phần đã xác minh.
- Route PIM đọc theo SKU mặc định tắt và bật bằng `pim.agent.read-enabled=true`. Luồng thử nghiệm chạy trên loopback. Quyền triển khai cho dữ liệu thật nằm ngoài phạm vi demo. Các route detail UUID cũ giữ hợp đồng hiện tại.

[PIM OpenAPI](../../contracts/openapi/catalog-api.yaml) · [Query](../../backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/PublishedSkuQuery.java) · [Agent controller](D:/DA2/springAI-CapstoneProject1/src/main/java/com/springagentic/springaiagent/adapters/web/PimDemoController.java) · [Fixture H2](pim-demo-h2.sql)

## 2. Ca chấp nhận

| Ca | Đầu vào hoặc điều kiện | Kỳ vọng |
|---|---|---|
| D1 | `DEMO-BTL-750`, hỏi tên và danh mục | Bình giữ nhiệt 750 mL, Gia dụng › Bình nước và product ID theo snapshot. |
| D2 | `DEMO-BTL-750`, hỏi mô tả mới nhất | Mô tả đã publish. Fixture có mô tả draft khác. |
| D3 | `DEMO-BTL-500`, sibling vắng khỏi snapshot | `NOT_PUBLISHED`. |
| D4 | `DEMO-MUG-300`, snapshot thiếu mô tả | Tên đã publish và thông báo thiếu mô tả. |
| D5 | `DEMO-KETTLE-1L`, family chưa publish | `NOT_PUBLISHED`. |
| D6 | `DEMO-NOT-FOUND` | Catalog 404, agent trả `NOT_FOUND`. |
| D7 | Catalog trả 503 | Agent trả `UNAVAILABLE`. |
| D8 | Taxonomy không tìm thấy | Vẫn trả thông tin sản phẩm đã xác minh và báo chưa xác minh được danh mục. |
| D9 | `EXT-SKU+042`, ngoài danh sách demo ban đầu | GET encode ký tự `+`, PIM trả snapshot đã publish. |
| Bổ sung | Kiểm tra HTTP cho `MASKED-SKU-043` | `NOT_PUBLISHED`, product ID, name, description và category ID đều rỗng. |

D7 và D8 dùng HTTP fixture để gây lỗi có kiểm soát. Các ca còn lại dùng backend PIM thật trên H2. Test đơn cũng xác minh model không thể chọn mã không xuất hiện trong câu hỏi.

## 3. Chạy lại

Build PIM từ thư mục gốc, sau đó khởi động trên loopback và nạp fixture H2.

```powershell
mvn -f backend-java/pom.xml package -pl pim-bootstrap -am
$fixtureUri = ([uri](Join-Path (Get-Location) 'docs/analysis/pim-demo-h2.sql')).AbsoluteUri
java -jar backend-java/pim-bootstrap/target/pim-bootstrap-1.0.0-SNAPSHOT.jar --server.address=127.0.0.1 --server.port=18081 --spring.profiles.active=standalone --spring.kafka.listener.auto-startup=false --pim.agent.read-enabled=true "--spring.jpa.properties.jakarta.persistence.sql-load-script-source=$fixtureUri"
```

Từ thư mục Đồ án 1, chạy test tích hợp và hồi quy. Bật thêm `-Dpim.test.live-llm=true` để chạy ca LLM thật. Test mặc định gọi Ollama tại `http://127.0.0.1:11434/v1/` với `qwen2.5:1.5b`. Có thể chọn provider OpenAI-compatible bằng `pim.test.llm-url`, `pim.test.llm-model` và biến môi trường `PIM_TEST_LLM_KEY`.

```powershell
.\mvnw.cmd -B '-Dtest=PimCatalogToolExecutorTest,CognitiveEngineUpgradesTest' '-Dpim.test.base-url=http://127.0.0.1:18081' '-Dpim.test.live-llm=true' test
```

Để chat tương tác, khởi động Đồ án 1 với cấu hình model của môi trường demo và tham số `--pim.demo.base-url=http://127.0.0.1:18081`. Nếu chạy Đồ án 1 trên cổng 18082, gửi câu hỏi như sau.

```powershell
$payload = @{ prompt = 'SKU DEMO-BTL-750 là sản phẩm gì và thuộc danh mục nào?' } | ConvertTo-Json -Compress
Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:18082/api/v1/agent/pim/chat' -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($payload))
```

## 4. Kết quả kỹ thuật

- PIM build thành công cả 9 module. 131 test qua.
- Kiểm tra HTTP xác nhận SKU published trả 200, thiếu SKU trả 404, SKU market-masked không trả các trường sản phẩm.
- Lỗi khôi phục biến thể đã publish được sửa ở JPA adapter. Các variant đã lưu được gắn khi khôi phục aggregate, còn lệnh thêm SKU mới tiếp tục dùng guard nghiệp vụ.
- Đồ án 1 qua 19 test, gồm 6 test adapter/luồng chat và 13 test hồi quy agent engine. Trong test tích hợp, cả 9 câu hỏi đạt với PIM H2 và model Qwen2.5 1.5B thật chạy cục bộ qua Ollama. D7 và D8 dùng HTTP fixture để mô phỏng sự cố upstream.
- Lần chạy đầu với Ollama, model chép kèm nhãn “SKU” ở D1. Prompt đã được làm rõ, mã được chuẩn hóa khi nhãn không nằm trong trích dẫn, và ca hồi quy đã qua. Lượt thử riêng với Gemini gặp lỗi kết nối ở một số request, nên kết quả chấp nhận dùng Ollama.
- Kiểm tra HTTP bổ sung xác nhận đầu vào chỉ có khoảng trắng trả 400 và SKU market-masked trả các trường sản phẩm rỗng. Demo dùng dữ liệu giả lập trên H2.
