package com.vsos.backend.service.accountrequest;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;

/** Strict, bounded XLSX intake. Does not evaluate formulas or resolve external resources. */
@Component
public class AccountRequestExcelParser {
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    public static final int MAX_ROWS = 500;
    private static final int MAX_ENTRY_BYTES = 10 * 1024 * 1024;
    private static final int MAX_UNCOMPRESSED_BYTES = 32 * 1024 * 1024;
    private static final int MAX_ENTRIES = 2000;
    private static final int MAX_PHYSICAL_CELLS = 5000;
    private static final int MAX_PHYSICAL_ROWS = 5000;
    private static final int MAX_SHARED_STRINGS = 5000;
    private static final List<String> HEADERS = List.of("last_name", "middle_name", "first_name", "personal_email", "role");
    private static final Pattern EMAIL = Pattern.compile("^[a-z0-9!#$%&'*+/=?^_`{|}~.-]+@[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+$");
    private static final String RELATIONSHIP_NS = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String HYPERLINK_RELATIONSHIP = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink";

    public record Item(int rowNumber, String lastName, String middleName, String firstName,
                       String personalEmail, String requestedRole) {}
    public record RowError(int rowNumber, String column, String message) {}

    public static class InvalidExcelException extends RuntimeException {
        private final List<RowError> errors;
        public InvalidExcelException(List<RowError> errors) {
            super("File Excel không hợp lệ");
            this.errors = List.copyOf(errors);
        }
        public List<RowError> errors() { return errors; }
    }

    public List<Item> parse(String filename, byte[] content) {
        if (filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            throw invalid(0, "file", "Chỉ chấp nhận file .xlsx");
        if (content == null || content.length == 0 || content.length > MAX_BYTES)
            throw invalid(0, "file", "File rỗng hoặc vượt quá 5 MiB");
        checkZip(content);
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            if (workbook.getNumberOfSheets() != 1 || !workbook.getExternalLinksTable().isEmpty())
                throw invalid(0, "file", "File phải có đúng một sheet và không có liên kết bên ngoài");
            Sheet sheet = workbook.getSheetAt(0);
            List<RowError> errors = new ArrayList<>();
            List<Item> items = new ArrayList<>();
            Set<String> emails = new HashSet<>();
            Row header = sheet.getRow(0);
            for (int col = 0; col < HEADERS.size(); col++) {
                Cell cell = header == null ? null : header.getCell(col);
                if (cell == null || cell.getCellType() != CellType.STRING || !HEADERS.get(col).equals(clean(cell.getStringCellValue())))
                    errors.add(new RowError(1, HEADERS.get(col), "Tên cột hoặc thứ tự cột không đúng mẫu"));
            }
            for (Row row : sheet) {
                int number = row.getRowNum() + 1;
                boolean hasData = false;
                for (Cell cell : row) {
                    if (cell.getCellType() != CellType.BLANK) hasData = true;
                    if (cell.getHyperlink() != null && (cell.getColumnIndex() != 3 || cell.getCellType() != CellType.STRING
                            || !isPlainMailto(cell.getHyperlink().getAddress())
                            || !cell.getHyperlink().getAddress().substring(7).equalsIgnoreCase(clean(cell.getStringCellValue()))))
                        errors.add(new RowError(number, column(cell.getColumnIndex()), "Chỉ cho phép liên kết email khớp với ô email cá nhân"));
                    if (cell.getCellType() == CellType.FORMULA)
                        errors.add(new RowError(number, column(cell.getColumnIndex()), "Không chấp nhận công thức"));
                    if (cell.getColumnIndex() >= HEADERS.size() && cell.getCellType() != CellType.BLANK)
                        errors.add(new RowError(number, column(cell.getColumnIndex()), "Chỉ chấp nhận đúng 5 cột"));
                }
                if (number == 1 || !hasData) continue;
                if (items.size() >= MAX_ROWS) {
                    errors.add(new RowError(number, "row", "Chỉ chấp nhận tối đa 500 dòng dữ liệu"));
                    continue;
                }
                String last = text(row, 0, errors), middle = text(row, 1, errors), first = text(row, 2, errors);
                String email = text(row, 3, errors).toLowerCase(Locale.ROOT);
                String role = text(row, 4, errors).toUpperCase(Locale.ROOT);
                required(last, number, "last_name", errors); required(first, number, "first_name", errors);
                length(last, 80, number, "last_name", errors); length(middle, 80, number, "middle_name", errors);
                length(first, 80, number, "first_name", errors); length(email, 255, number, "personal_email", errors);
                if (email.codePointCount(0, email.length()) > 255) {
                    // The length error above is sufficient; do not run the regex on an unbounded cell.
                } else if (email.isEmpty() || !EMAIL.matcher(email).matches() || email.startsWith(".") || email.contains("..") || email.contains(".@"))
                    errors.add(new RowError(number, "personal_email", "Email không hợp lệ"));
                else if (email.endsWith("@vehicsim.com"))
                    errors.add(new RowError(number, "personal_email", "Email @vehicsim.com chỉ dùng để đăng nhập, không phải hộp thư cá nhân"));
                else if (!emails.add(email))
                    errors.add(new RowError(number, "personal_email", "Email bị trùng trong file"));
                if (!role.equals("ENGINEER") && !role.equals("REVIEWER"))
                    errors.add(new RowError(number, "role", "Role phải là ENGINEER hoặc REVIEWER"));
                items.add(new Item(number, last, middle.isEmpty() ? null : middle, first, email, role));
            }
            if (items.isEmpty()) errors.add(new RowError(0, "file", "File không có dòng dữ liệu"));
            if (!errors.isEmpty()) throw new InvalidExcelException(errors);
            return List.copyOf(items);
        } catch (InvalidExcelException e) {
            throw e;
        } catch (Exception e) {
            throw invalid(0, "file", "File XLSX bị hỏng hoặc không hợp lệ");
        }
    }

    public byte[] template() {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            Row header = workbook.createSheet("Members").createRow(0);
            for (int i = 0; i < HEADERS.size(); i++) header.createCell(i).setCellValue(HEADERS.get(i));
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Không tạo được file mẫu", e);
        }
    }

    private static String text(Row row, int index, List<RowError> errors) {
        Cell cell = row.getCell(index);
        if (cell == null || cell.getCellType() == CellType.BLANK) return "";
        if (cell.getCellType() != CellType.STRING) {
            if (cell.getCellType() != CellType.FORMULA)
                errors.add(new RowError(row.getRowNum() + 1, column(index), "Giá trị phải là văn bản"));
            return "";
        }
        return clean(cell.getStringCellValue());
    }

    private static String clean(String value) { return value.replaceAll("(?U)\\s+", " ").strip(); }
    private static String column(int index) { return index < HEADERS.size() ? HEADERS.get(index) : "column_" + (index + 1); }
    private static void required(String value, int row, String col, List<RowError> errors) {
        if (value.isEmpty()) errors.add(new RowError(row, col, "Trường bắt buộc"));
    }
    private static void length(String value, int limit, int row, String col, List<RowError> errors) {
        if (value.codePointCount(0, value.length()) > limit) errors.add(new RowError(row, col, "Vượt quá " + limit + " ký tự"));
    }
    private static InvalidExcelException invalid(int row, String column, String message) {
        return new InvalidExcelException(List.of(new RowError(row, column, message)));
    }

    /** Bound decompression before POI opens the package, and reject active/external content. */
    private static void checkZip(byte[] bytes) {
        if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K' || bytes[2] != 3 || bytes[3] != 4)
            throw invalid(0, "file", "File không phải XLSX");
        int total = 0, entries = 0;
        int[] xmlCounts = new int[3]; // cells, rows, shared strings across the whole package
        Set<String> names = new HashSet<>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName().toLowerCase(Locale.ROOT);
                if (++entries > MAX_ENTRIES || !names.add(name) || name.contains("..") || name.startsWith("/") || name.contains("\\"))
                    throw invalid(0, "file", "Cấu trúc XLSX không hợp lệ");
                if (name.contains("vbaproject") || name.startsWith("xl/externallinks/") || name.startsWith("xl/activex/") || name.startsWith("xl/embeddings/"))
                    throw invalid(0, "file", "Không chấp nhận macro hoặc liên kết bên ngoài");
                // Inspect every XML part: relationships can point to nonstandard worksheet paths.
                boolean inspect = name.endsWith(".rels") || name.endsWith(".xml");
                var text = inspect ? new ByteArrayOutputStream() : null;
                int size = 0, read;
                while ((read = zip.read(buffer)) != -1) {
                    size += read; total += read;
                    if (size > MAX_ENTRY_BYTES || total > MAX_UNCOMPRESSED_BYTES)
                        throw invalid(0, "file", "Nội dung giải nén vượt giới hạn");
                    if (inspect) text.write(buffer, 0, read);
                }
                if (inspect) {
                    checkPackageXml(text.toByteArray(), xmlCounts, name.endsWith(".rels"));
                }
            }
            if (entries == 0) throw invalid(0, "file", "File không phải XLSX");
        } catch (InvalidExcelException e) {
            throw e;
        } catch (IOException | IllegalArgumentException e) {
            throw invalid(0, "file", "File XLSX bị hỏng hoặc không hợp lệ");
        }
    }

    private static boolean isPlainMailto(String target) {
        if (target == null || target.length() > 262 || !target.regionMatches(true, 0, "mailto:", 0, 7)) return false;
        String address = target.substring(7).toLowerCase(Locale.ROOT);
        return address.length() <= 255 && address.indexOf('?') < 0 && address.indexOf('#') < 0 && address.indexOf('%') < 0
                && EMAIL.matcher(address).matches() && !address.startsWith(".") && !address.contains("..") && !address.contains(".@");
    }

    private static void checkPackageXml(byte[] xml, int[] counts, boolean relationshipsPart) {
        try {
            XMLInputFactory factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
            var reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
            try {
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.DTD) throw invalid(0, "file", "Không chấp nhận DTD");
                    if (event != XMLStreamConstants.START_ELEMENT) continue;
                    String element = reader.getLocalName();
                    boolean plainEmailHyperlink = relationshipsPart && element.equals("Relationship")
                            && RELATIONSHIP_NS.equals(reader.getNamespaceURI())
                            && HYPERLINK_RELATIONSHIP.equals(reader.getAttributeValue(null, "Type"))
                            && isPlainMailto(reader.getAttributeValue(null, "Target"));
                    if (element.equals("c") && ++counts[0] > MAX_PHYSICAL_CELLS)
                        throw invalid(0, "file", "File có quá nhiều ô; hãy dùng file mẫu");
                    if (element.equals("row") && ++counts[1] > MAX_PHYSICAL_ROWS)
                        throw invalid(0, "file", "File có quá nhiều dòng; hãy dùng file mẫu");
                    if (element.equals("si") && ++counts[2] > MAX_SHARED_STRINGS)
                        throw invalid(0, "file", "File có quá nhiều chuỗi; hãy dùng file mẫu");
                    for (int i = 0; i < reader.getAttributeCount(); i++) {
                        String key = reader.getAttributeLocalName(i);
                        String value = reader.getAttributeValue(i);
                        if ((key.equalsIgnoreCase("TargetMode") && value.equalsIgnoreCase("External") && !plainEmailHyperlink) ||
                                value.toLowerCase(Locale.ROOT).contains("macroenabled"))
                            throw invalid(0, "file", "Không chấp nhận macro hoặc liên kết bên ngoài");
                    }
                }
            } finally { reader.close(); }
        } catch (InvalidExcelException e) {
            throw e;
        } catch (Exception e) {
            throw invalid(0, "file", "Cấu trúc XLSX không hợp lệ");
        }
    }
}
