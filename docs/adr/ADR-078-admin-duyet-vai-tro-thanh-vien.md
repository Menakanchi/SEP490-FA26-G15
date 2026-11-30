# ADR-078 — Admin duyệt yêu cầu cấp vai trò thành viên

**Trạng thái:** Accepted 30/11/2026 theo yêu cầu người dùng. Thay phần Manager tự cấp role của ADR-045.

Manager tiếp tục thêm trực tiếp tài khoản ENGINEER hoặc REVIEWER có sẵn, giữ nguyên role. Với tài khoản
EXPERIENCER, Manager đề nghị một trong hai role cho workspace mình quản lý; Admin duyệt hoặc từ chối.
Trước khi duyệt không đổi role và không thêm membership. Khi duyệt, kiểm lại workspace, Manager, tài khoản
và membership; cấp role và thêm thành viên trong cùng giao dịch. Role do Admin cấp không tự hạ khi rời workspace.
Thông báo gửi Admin lúc đề nghị và Manager khi quyết định; thành viên được thông báo khi được thêm.
Một người có tối đa một yêu cầu chờ cho cùng workspace. Yêu cầu không còn hợp lệ vẫn có thể bị từ chối.
Membership cũ và nguồn gốc role trước thay đổi được giữ nguyên.
