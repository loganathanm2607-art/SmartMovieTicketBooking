import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight, dependency-free PDF 1.4 writer for exporting digital movie tickets.
 * Generates clean single-page A4 PDF files with blue & white ticket styling.
 */
public final class SimplePdfWriter {
    private SimplePdfWriter() {
    }

    public static void writeTicketPdf(
            File outputFile,
            String bookingId,
            String customerName,
            String movieName,
            String showTime,
            String seatNumbers,
            String ticketPrice,
            String bookingDate,
            String rfidStatus,
            String rfidUid
    ) throws IOException {
        StringBuilder stream = new StringBuilder();

        // Page size A4: 595 x 842 pt
        // Outer blue border box
        stream.append("0.08 0.40 0.75 RG 2 w 50 420 495 360 re S\n");
        // Blue header banner
        stream.append("0.08 0.40 0.75 rg 50 715 495 65 re f\n");

        // Header title (white text)
        addText(stream, "F2", 18, 1, 1, 1, 70, 750, "SMART MOVIE TICKET BOOKING SYSTEM");
        addText(stream, "F1", 11, 0.85, 0.92, 1, 70, 730, "Official RFID-Verified Digital Cinema E-Ticket");

        // Booking ID badge
        stream.append("0.94 0.97 1.00 rg 65 655 465 42 re f\n");
        stream.append("0.75 0.85 0.96 RG 1 w 65 655 465 42 re S\n");
        addText(stream, "F2", 13, 0.06, 0.16, 0.29, 80, 672, "BOOKING ID: " + safe(bookingId));
        addText(stream, "F2", 11, 0.18, 0.49, 0.20, 355, 672, safe(rfidStatus));

        // Ticket details rows
        int y = 620;
        int gap = 28;
        addRow(stream, "Customer Name:", safe(customerName), y); y -= gap;
        addRow(stream, "Movie Title:", safe(movieName), y); y -= gap;
        addRow(stream, "Show Time:", safe(showTime), y); y -= gap;
        addRow(stream, "Seat Number(s):", safe(seatNumbers), y); y -= gap;
        addRow(stream, "Total Ticket Price:", safe(ticketPrice), y); y -= gap;
        addRow(stream, "Booking Date:", safe(bookingDate), y); y -= gap;
        addRow(stream, "RFID Card UID:", safe(rfidUid), y);

        // Divider line & footer
        stream.append("0.82 0.88 0.95 RG 1 w 65 448 m 530 448 l S\n");
        addText(stream, "F1", 9, 0.37, 0.42, 0.52, 70, 432,
                "Present this ticket at the cinema entry gate. Verified via ESP32 + RC522 RFID & MySQL.");

        byte[] contentBytes = stream.toString().getBytes(StandardCharsets.ISO_8859_1);

        // Build minimal PDF objects
        List<byte[]> objects = new ArrayList<>();
        objects.add("<< /Type /Catalog /Pages 2 0 R >>".getBytes(StandardCharsets.US_ASCII));
        objects.add("<< /Type /Pages /Kids [3 0 R] /Count 1 >>".getBytes(StandardCharsets.US_ASCII));
        objects.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >>"
                .getBytes(StandardCharsets.US_ASCII));
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>".getBytes(StandardCharsets.US_ASCII));
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>".getBytes(StandardCharsets.US_ASCII));

        ByteArrayOutputStream obj6 = new ByteArrayOutputStream();
        obj6.write(("<< /Length " + contentBytes.length + " >>\nstream\n").getBytes(StandardCharsets.US_ASCII));
        obj6.write(contentBytes);
        obj6.write("\nendstream".getBytes(StandardCharsets.US_ASCII));
        objects.add(obj6.toByteArray());

        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        pdf.write("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII));

        List<Integer> offsets = new ArrayList<>();
        for (int i = 0; i < objects.size(); i++) {
            offsets.add(pdf.size());
            pdf.write(((i + 1) + " 0 obj\n").getBytes(StandardCharsets.US_ASCII));
            pdf.write(objects.get(i));
            pdf.write("\nendobj\n".getBytes(StandardCharsets.US_ASCII));
        }

        int xrefStart = pdf.size();
        pdf.write(("xref\n0 " + (objects.size() + 1) + "\n").getBytes(StandardCharsets.US_ASCII));
        pdf.write("0000000000 65535 f \n".getBytes(StandardCharsets.US_ASCII));
        for (int off : offsets) {
            pdf.write(String.format("%010d 00000 n \n", off).getBytes(StandardCharsets.US_ASCII));
        }
        pdf.write(("trailer\n<< /Size " + (objects.size() + 1) + " /Root 1 0 R >>\nstartxref\n" + xrefStart + "\n%%EOF\n")
                .getBytes(StandardCharsets.US_ASCII));

        if (outputFile.getParentFile() != null) {
            outputFile.getParentFile().mkdirs();
        }
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            fos.write(pdf.toByteArray());
        }
    }

    private static void addRow(StringBuilder sb, String label, String value, int y) {
        addText(sb, "F2", 11, 0.37, 0.42, 0.52, 80, y, label);
        addText(sb, "F1", 12, 0.09, 0.17, 0.30, 220, y, value);
    }

    private static void addText(StringBuilder sb, String font, int size, double r, double g, double b, int x, int y, String text) {
        sb.append("BT /").append(font).append(" ").append(size).append(" Tf ")
          .append(String.format(java.util.Locale.US, "%.2f %.2f %.2f rg ", r, g, b))
          .append(x).append(" ").append(y).append(" Td (").append(escapePdfText(text)).append(") Tj ET\n");
    }

    private static String escapePdfText(String s) {
        return s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
    }

    private static String safe(String s) {
        if (s == null) return "-";
        // Replace non-ASCII characters (like Rupee symbol) for standard Helvetica PDF Type1 compatibility
        return s.replace("\u20B9", "Rs. ").replaceAll("[^\\x20-\\x7E]", " ");
    }
}
