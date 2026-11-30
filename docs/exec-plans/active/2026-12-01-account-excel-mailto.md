# Sửa kiểm tra Excel yêu cầu cấp tài khoản

File thực tế có các hyperlink `mailto:` do Excel tạo cho ô email, bị kiểm tra ZIP từ chối như liên kết ngoài. Các hyperlink khớp ô email; ba dòng trong file dùng cùng một email nên vẫn phải sửa thành email riêng trước khi gửi.

Chỉ chấp nhận relationship hyperlink chuẩn tới `mailto:` đơn giản, không query/fragment hoặc mã hóa, và phải khớp với văn bản ở cột `personal_email`. Không thực thi hoặc truy cập liên kết; file gốc vẫn được lưu. Tiếp tục chặn các liên kết ngoài khác, công thức, macro và nội dung nhúng, giữ giới hạn tài nguyên. Đây là điều chỉnh cho mô tả Phase 01 vốn chặn toàn bộ external relationship.

Kiểm thử: 46 bài Java PASS, bao gồm template có hyperlink email, các liên kết không hợp lệ và security/service. Đọc file người dùng với parser mới chỉ còn báo email trùng ở dòng 3 và 4; không ghi địa chỉ email vào báo cáo. Chưa triển khai lên server; không gửi email hay thay DB.
