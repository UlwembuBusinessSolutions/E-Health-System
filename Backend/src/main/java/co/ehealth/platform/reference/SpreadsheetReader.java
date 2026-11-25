package co.ehealth.platform.reference;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

// Reads the reference-data spreadsheets admins upload (the Standard Treatment
// Guideline, allergy lists): .xlsx workbooks and .csv files, as rows of text
// per sheet. No library: an .xlsx file is a zip of XML parts, read here with
// StAX with DTDs and external entities switched off, and with size limits so
// a hostile file can't exhaust memory.
final class SpreadsheetReader {

    static final long MAX_FILE_BYTES = 20L * 1024 * 1024;
    private static final long MAX_PART_BYTES = 60L * 1024 * 1024;
    private static final int MAX_ROWS = 50_000;

    private SpreadsheetReader() {
    }

    // Sheet name -> rows; a CSV file is one sheet called "csv".
    static Map<String, List<List<String>>> read(String fileName, byte[] bytes) {
        if (bytes.length > MAX_FILE_BYTES) {
            throw new ReferenceDataException("The file is too big (at most 20 MB).");
        }
        String name = fileName == null ? "" : fileName.toLowerCase();
        if (name.endsWith(".csv") || name.endsWith(".txt")) {
            return Map.of("csv", csv(new String(bytes, StandardCharsets.UTF_8)));
        }
        if (name.endsWith(".xlsx") || (bytes.length > 2 && bytes[0] == 'P' && bytes[1] == 'K')) {
            return xlsx(bytes);
        }
        throw new ReferenceDataException("Upload an Excel workbook (.xlsx) or a CSV file.");
    }

    // ------------------------------------------------------------------ csv

    static List<List<String>> csv(String text) {
        if (!text.isEmpty() && text.charAt(0) == '﻿') {
            text = text.substring(1);
        }
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(cell.toString());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
                if (rows.size() > MAX_ROWS) {
                    throw new ReferenceDataException("The file has too many rows (at most " + MAX_ROWS + ").");
                }
            } else {
                cell.append(c);
            }
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }

    // ----------------------------------------------------------------- xlsx

    private static Map<String, List<List<String>>> xlsx(byte[] bytes) {
        Map<String, byte[]> parts = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            long total = 0;
            while ((entry = zip.getNextEntry()) != null) {
                String n = entry.getName();
                if (!(n.equals("xl/workbook.xml") || n.equals("xl/sharedStrings.xml") || n.equals("xl/_rels/workbook.xml.rels")
                        || n.startsWith("xl/worksheets/sheet"))) {
                    continue;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[16384];
                int read;
                while ((read = zip.read(buffer)) > 0) {
                    total += read;
                    if (total > MAX_PART_BYTES) {
                        throw new ReferenceDataException("The workbook is too big once unpacked.");
                    }
                    out.write(buffer, 0, read);
                }
                parts.put(n, out.toByteArray());
            }
        } catch (IOException e) {
            throw new ReferenceDataException("The file couldn't be read as an Excel workbook.");
        }
        if (!parts.containsKey("xl/workbook.xml")) {
            throw new ReferenceDataException("The file couldn't be read as an Excel workbook.");
        }
        try {
            List<String> shared = sharedStrings(parts.get("xl/sharedStrings.xml"));
            Map<String, String> targets = relationships(parts.get("xl/_rels/workbook.xml.rels"));
            Map<String, List<List<String>>> sheets = new LinkedHashMap<>();
            for (Map.Entry<String, String> sheet : sheetIds(parts.get("xl/workbook.xml")).entrySet()) {
                String target = targets.get(sheet.getValue());
                if (target == null) {
                    continue;
                }
                target = target.startsWith("/") ? target.substring(1) : target;
                if (!target.startsWith("xl/")) {
                    target = "xl/" + target;
                }
                byte[] xml = parts.get(target);
                if (xml != null) {
                    sheets.put(sheet.getKey(), sheetRows(xml, shared));
                }
            }
            return sheets;
        } catch (XMLStreamException e) {
            throw new ReferenceDataException("The workbook's contents couldn't be read.");
        }
    }

    private static XMLStreamReader reader(byte[] xml) throws XMLStreamException {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory.createXMLStreamReader(new ByteArrayInputStream(xml));
    }

    private static List<String> sharedStrings(byte[] xml) throws XMLStreamException {
        List<String> strings = new ArrayList<>();
        if (xml == null) {
            return strings;
        }
        XMLStreamReader r = reader(xml);
        StringBuilder current = null;
        boolean inText = false;
        while (r.hasNext()) {
            int event = r.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                switch (r.getLocalName()) {
                    case "si" -> current = new StringBuilder();
                    case "t" -> inText = true;
                    case "rPh" -> inText = false; // phonetic hints aren't part of the text
                    default -> { }
                }
            } else if (event == XMLStreamConstants.CHARACTERS && inText && current != null) {
                current.append(r.getText());
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                if ("t".equals(r.getLocalName())) {
                    inText = false;
                } else if ("si".equals(r.getLocalName()) && current != null) {
                    strings.add(current.toString());
                    current = null;
                }
            }
        }
        return strings;
    }

    private static Map<String, String> relationships(byte[] xml) throws XMLStreamException {
        Map<String, String> map = new HashMap<>();
        if (xml == null) {
            return map;
        }
        XMLStreamReader r = reader(xml);
        while (r.hasNext()) {
            if (r.next() == XMLStreamConstants.START_ELEMENT && "Relationship".equals(r.getLocalName())) {
                map.put(r.getAttributeValue(null, "Id"), r.getAttributeValue(null, "Target"));
            }
        }
        return map;
    }

    private static Map<String, String> sheetIds(byte[] xml) throws XMLStreamException {
        Map<String, String> sheets = new LinkedHashMap<>();
        XMLStreamReader r = reader(xml);
        while (r.hasNext()) {
            if (r.next() == XMLStreamConstants.START_ELEMENT && "sheet".equals(r.getLocalName())) {
                String id = null;
                for (int i = 0; i < r.getAttributeCount(); i++) {
                    if ("id".equals(r.getAttributeLocalName(i))) {
                        id = r.getAttributeValue(i);
                    }
                }
                sheets.put(r.getAttributeValue(null, "name"), id);
            }
        }
        return sheets;
    }

    private static List<List<String>> sheetRows(byte[] xml, List<String> shared) throws XMLStreamException {
        List<List<String>> rows = new ArrayList<>();
        XMLStreamReader r = reader(xml);
        Map<Integer, String> row = null;
        String ref = null;
        String type = null;
        StringBuilder value = null;
        boolean capture = false;
        while (r.hasNext()) {
            int event = r.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                switch (r.getLocalName()) {
                    case "row" -> row = new HashMap<>();
                    case "c" -> {
                        ref = r.getAttributeValue(null, "r");
                        type = r.getAttributeValue(null, "t");
                        value = new StringBuilder();
                    }
                    case "v", "t" -> capture = value != null;
                    default -> { }
                }
            } else if (event == XMLStreamConstants.CHARACTERS && capture) {
                value.append(r.getText());
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                switch (r.getLocalName()) {
                    case "v", "t" -> capture = false;
                    case "c" -> {
                        if (row != null && value != null && ref != null) {
                            String text = value.toString();
                            if ("s".equals(type) && !text.isEmpty()) {
                                int index = Integer.parseInt(text.trim());
                                text = index < shared.size() ? shared.get(index) : "";
                            } else if ("b".equals(type)) {
                                text = "1".equals(text) ? "TRUE" : "FALSE";
                            }
                            row.put(column(ref), text);
                        }
                        value = null;
                    }
                    case "row" -> {
                        int width = row == null || row.isEmpty() ? 0 : row.keySet().stream().max(Integer::compare).orElse(0) + 1;
                        List<String> cells = new ArrayList<>(width);
                        for (int i = 0; i < width; i++) {
                            cells.add(row.getOrDefault(i, ""));
                        }
                        rows.add(cells);
                        if (rows.size() > MAX_ROWS) {
                            throw new ReferenceDataException("The workbook has too many rows (at most " + MAX_ROWS + ").");
                        }
                        row = null;
                    }
                    default -> { }
                }
            }
        }
        return rows;
    }

    private static int column(String ref) {
        int n = 0;
        for (char c : ref.toCharArray()) {
            if (c < 'A' || c > 'Z') {
                break;
            }
            n = n * 26 + (c - 'A' + 1);
        }
        return n - 1;
    }

    static byte[] readAll(InputStream in) throws IOException {
        return in.readNBytes((int) MAX_FILE_BYTES + 1);
    }
}
