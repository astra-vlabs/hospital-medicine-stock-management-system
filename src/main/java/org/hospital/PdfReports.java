package org.hospital;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

public final class PdfReports {
  public static void export(Path path, String title, String range, List<Map<String, Object>> rows)
      throws IOException {
    try (var doc = new PDDocument()) {
      PDFont font;
      try (var stream = PdfReports.class.getResourceAsStream("/fonts/NotoSans-Regular.ttf")) {
        font = PDType0Font.load(doc, java.util.Objects.requireNonNull(stream));
      }
      var lines = new ArrayList<String>();
      lines.add(title);
      lines.add("Hospital Medicine Stock Management System");
      lines.add(range);
      lines.add("Generated: " + java.time.LocalDateTime.now());
      lines.add("");
      if (rows.isEmpty()) lines.add("No records for this period.");
      int index = 1;
      for (var row : rows) {
        lines.add("Record " + index++);
        for (var e : row.entrySet()) {
          String value = e.getKey().replace('_', ' ') + ": " + Objects.toString(e.getValue(), "");
          while (value.length() > 100) {
            lines.add(value.substring(0, 100));
            value = value.substring(100);
          }
          lines.add(value);
        }
        lines.add("");
      }
      var wrapped = new ArrayList<String>();
      for (String line : lines) {
        line = line.replaceAll("[\\r\\n\\t]", " ");
        StringBuilder part = new StringBuilder();
        for (int offset = 0; offset < line.length(); ) {
          int cp = line.codePointAt(offset);
          String character = new String(Character.toChars(cp));
          offset += Character.charCount(cp);
          try {
            font.encode(character);
          } catch (IllegalArgumentException unsupported) {
            character = "?";
          }
          if (font.getStringWidth(part + character) * 10 / 1000 > 510) {
            wrapped.add(part.toString());
            part.setLength(0);
          }
          part.append(character);
        }
        wrapped.add(part.toString());
      }
      lines = wrapped;
      int pageNo = 1;
      for (int start = 0; start < lines.size(); start += 45) {
        PDPage page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        try (var cs = new PDPageContentStream(doc, page)) {
          cs.beginText();
          cs.setFont(font, 10);
          cs.newLineAtOffset(40, 795);
          cs.setLeading(16);
          for (int i = start; i < Math.min(start + 45, lines.size()); i++) {
            cs.showText(lines.get(i));
            cs.newLine();
          }
          cs.endText();
          cs.beginText();
          cs.setFont(font, 9);
          cs.newLineAtOffset(40, 25);
          cs.showText("Hospital pharmacy | Page " + pageNo++);
          cs.endText();
        }
      }
      doc.save(path.toFile());
    }
  }
}
