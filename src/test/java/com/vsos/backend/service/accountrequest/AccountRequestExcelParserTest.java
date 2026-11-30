package com.vsos.backend.service.accountrequest;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.*;

class AccountRequestExcelParserTest {
    private final AccountRequestExcelParser parser = new AccountRequestExcelParser();
    private static final String[] HEADERS = {"last_name", "middle_name", "first_name", "personal_email", "role"};

    private byte[] workbook(Consumer<XSSFWorkbook> edit) throws Exception {
        try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Members");
            Row head = sheet.createRow(0);
            for (int i = 0; i < HEADERS.length; i++) head.createCell(i).setCellValue(HEADERS[i]);
            edit.accept(book);
            book.write(out);
            return out.toByteArray();
        }
    }
    private static void row(XSSFWorkbook book, int index, String... values) {
        var row = book.getSheetAt(0).createRow(index);
        for (int i = 0; i < values.length; i++) if (values[i] != null) row.createCell(i).setCellValue(values[i]);
    }
    private AccountRequestExcelParser.InvalidExcelException bad(byte[] bytes) {
        return catchThrowableOfType(() -> parser.parse("members.xlsx", bytes), AccountRequestExcelParser.InvalidExcelException.class);
    }
    private static byte[] zip(String name, byte[] content) throws Exception {
        try (var out = new ByteArrayOutputStream(); var z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry(name)); z.write(content); z.closeEntry(); z.finish(); return out.toByteArray();
        }
    }

    @Test void validVietnameseNamesNormalizeAndRoundTripTemplate() throws Exception {
        var items = parser.parse("DanhSach.XLSX", workbook(book -> {
            row(book, 1, " Nguyễn  ", " Thị ", "  Ánh  ", "  ANH@Example.COM ", " engineer ");
            row(book, 2, "Trần", "", "An", "an@example.com", "REVIEWER");
        }));
        assertThat(items).containsExactly(
                new AccountRequestExcelParser.Item(2, "Nguyễn", "Thị", "Ánh", "anh@example.com", "ENGINEER"),
                new AccountRequestExcelParser.Item(3, "Trần", null, "An", "an@example.com", "REVIEWER"));
        try (var book = new XSSFWorkbook(new java.io.ByteArrayInputStream(parser.template()))) {
            for (int i = 0; i < HEADERS.length; i++) assertThat(book.getSheetAt(0).getRow(0).getCell(i).getStringCellValue()).isEqualTo(HEADERS[i]);
        }
    }

    @Test void invalidExtensionsPayloadAndSizeAreRejected() throws Exception {
        byte[] valid = workbook(book -> row(book, 1, "A", "", "B", "a@example.com", "ENGINEER"));
        assertThatThrownBy(() -> parser.parse("members.xls", valid)).isInstanceOf(AccountRequestExcelParser.InvalidExcelException.class);
        assertThat(bad("not xlsx".getBytes(StandardCharsets.UTF_8)).errors()).extracting("column").contains("file");
        assertThat(bad(new byte[AccountRequestExcelParser.MAX_BYTES + 1]).errors()).extracting("column").contains("file");
        assertThat(bad(new byte[]{'P', 'K', 3, 4, 1, 2, 3}).errors()).extracting("column").contains("file");
    }

    @Test void invalidHeadersRowsAndDuplicatesReportSpecificRowAndColumn() throws Exception {
        var failure = bad(workbook(book -> {
            book.getSheetAt(0).getRow(0).getCell(1).setCellValue("wrong");
            row(book, 1, "", "", "B", "bad", "ADMIN");
            row(book, 2, "A".repeat(81), "", "B", "Dup@example.com", "ENGINEER");
            row(book, 3, "A", "", "B", "dup@example.com", "REVIEWER", "extra");
        }));
        assertThat(failure.errors()).contains(
                new AccountRequestExcelParser.RowError(1, "middle_name", "Tên cột hoặc thứ tự cột không đúng mẫu"),
                new AccountRequestExcelParser.RowError(2, "last_name", "Trường bắt buộc"),
                new AccountRequestExcelParser.RowError(2, "personal_email", "Email không hợp lệ"),
                new AccountRequestExcelParser.RowError(2, "role", "Role phải là ENGINEER hoặc REVIEWER"),
                new AccountRequestExcelParser.RowError(3, "last_name", "Vượt quá 80 ký tự"),
                new AccountRequestExcelParser.RowError(4, "personal_email", "Email bị trùng trong file"),
                new AccountRequestExcelParser.RowError(4, "column_6", "Chỉ chấp nhận đúng 5 cột"));
    }

    @Test void refusesFormulaInHeaderAndDataAndRowsAfterLimit() throws Exception {
        var failure = bad(workbook(book -> {
            book.getSheetAt(0).getRow(0).getCell(0).setCellFormula("\"last_name\"");
            row(book, 1, "A", "", "B", "a@example.com", "ENGINEER");
            book.getSheetAt(0).getRow(1).getCell(0).setCellFormula("\"A\"");
            for (int i = 2; i <= 500; i++)
                row(book, i, "A", "", "B", "person" + i + "@example.com", "ENGINEER");
            row(book, 501, "B", "", "C", "b@example.com", "ENGINEER");
        }));
        assertThat(failure.errors()).contains(
                new AccountRequestExcelParser.RowError(1, "last_name", "Không chấp nhận công thức"),
                new AccountRequestExcelParser.RowError(2, "last_name", "Không chấp nhận công thức"),
                new AccountRequestExcelParser.RowError(502, "row", "Chỉ chấp nhận tối đa 500 dòng dữ liệu"));
    }

    @Test void sparseRowsAreCountedByDataNotTheirExcelPosition() throws Exception {
        var items = parser.parse("members.xlsx", workbook(book ->
                row(book, 501, "Nguyễn", "", "An", "an@example.com", "ENGINEER")));
        assertThat(items).singleElement().extracting(AccountRequestExcelParser.Item::rowNumber).isEqualTo(502);
    }

    @Test void overlongEmailDoesNotRunRegexOnUnboundedCell() throws Exception {
        String longEmail = "a@" + java.util.stream.IntStream.range(0, 4000)
                .mapToObj(i -> i + ".").collect(java.util.stream.Collectors.joining()) + "example.com";
        var failure = bad(workbook(book -> row(book, 1, "A", "", "B", longEmail, "ENGINEER")));
        assertThat(failure.errors()).contains(new AccountRequestExcelParser.RowError(2, "personal_email", "Vượt quá 255 ký tự"));
    }

    @Test void rejectsInternalLoginDomainAsPersonalMailboxCaseInsensitively() throws Exception {
        var failure = bad(workbook(book -> row(book, 1, "Nguyễn", "", "An", "An@VehicSim.Com", "ENGINEER")));
        assertThat(failure.errors()).contains(new AccountRequestExcelParser.RowError(2, "personal_email",
                "Email @vehicsim.com chỉ dùng để đăng nhập, không phải hộp thư cá nhân"));
    }

    @Test void rejectsExternalRelationshipsMacrosAndDecompressionBomb() throws Exception {
        byte[] rel = "<?xml version=\"1.0\"?><Relationships><Relationship TargetMode=\"External\"/></Relationships>".getBytes(StandardCharsets.UTF_8);
        assertThat(bad(zip("_rels/.rels", rel)).errors()).extracting("message").anyMatch(s -> s.toString().contains("liên kết"));
        assertThat(bad(zip("xl/vbaProject.bin", new byte[1])).errors()).extracting("message").anyMatch(s -> s.toString().contains("macro"));
        assertThat(bad(zip("xl/worksheets/sheet1.xml", new byte[11 * 1024 * 1024])).errors()).extracting("message").anyMatch(s -> s.toString().contains("giải nén"));
    }

    @Test void preflightRejectsExcessiveCellsBeforeOpeningWorkbook() throws Exception {
        byte[] excessiveCells = workbook(book -> {
            for (int i = 1; i <= 501; i++) {
                var row = book.getSheetAt(0).createRow(i);
                for (int j = 0; j < 10; j++) row.createCell(j).setBlank();
            }
        });
        assertThat(bad(excessiveCells).errors()).contains(
                new AccountRequestExcelParser.RowError(0, "file", "File có quá nhiều ô; hãy dùng file mẫu"));
        byte[] alternatePart = ("<root>" + "<c/>".repeat(5001) + "</root>").getBytes(StandardCharsets.UTF_8);
        assertThat(bad(zip("xl/nonstandard.xml", alternatePart)).errors()).contains(
                new AccountRequestExcelParser.RowError(0, "file", "File có quá nhiều ô; hãy dùng file mẫu"));
    }
}
