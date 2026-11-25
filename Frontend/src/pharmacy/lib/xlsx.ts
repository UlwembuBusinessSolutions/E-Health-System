// Reads the first worksheet of an .xlsx file into rows of text, in the
// browser and without a library: an .xlsx is a zip of XML files, and the
// browser can already inflate zip entries (DecompressionStream "deflate-raw").
// Enough for product lists; formulas come through as their saved values.

const EOCD = 0x06054b50;
const CENTRAL = 0x02014b50;

interface ZipEntry {
  method: number;
  compressedSize: number;
  localOffset: number;
}

/** One row of the sheet with its real row number (1-based, as Excel shows it). */
export interface SheetRow {
  rowNumber: number;
  cells: string[];
}

function readCentralDirectory(view: DataView): Map<string, ZipEntry> {
  let end = -1;
  for (let i = view.byteLength - 22; i >= Math.max(0, view.byteLength - 65_557); i--) {
    if (view.getUint32(i, true) === EOCD) {
      end = i;
      break;
    }
  }
  if (end < 0) throw new Error("This is not an Excel (.xlsx) file.");
  const count = view.getUint16(end + 10, true);
  let at = view.getUint32(end + 16, true);
  const decoder = new TextDecoder();
  const entries = new Map<string, ZipEntry>();
  for (let n = 0; n < count && view.getUint32(at, true) === CENTRAL; n++) {
    const nameLength = view.getUint16(at + 28, true);
    const extraLength = view.getUint16(at + 30, true);
    const commentLength = view.getUint16(at + 32, true);
    const name = decoder.decode(new Uint8Array(view.buffer as ArrayBuffer, view.byteOffset + at + 46, nameLength));
    entries.set(name, {
      method: view.getUint16(at + 10, true),
      compressedSize: view.getUint32(at + 20, true),
      localOffset: view.getUint32(at + 42, true),
    });
    at += 46 + nameLength + extraLength + commentLength;
  }
  return entries;
}

async function readEntry(view: DataView, entry: ZipEntry): Promise<string> {
  const start = entry.localOffset + 30 + view.getUint16(entry.localOffset + 26, true) + view.getUint16(entry.localOffset + 28, true);
  const bytes = new Uint8Array(view.buffer as ArrayBuffer, view.byteOffset + start, entry.compressedSize);
  if (entry.method === 0) return new TextDecoder().decode(bytes);
  if (entry.method !== 8) throw new Error("This Excel file uses a compression this page cannot read. Save it as CSV instead.");
  const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
  return new Response(stream).text();
}

const xml = (text: string) => new DOMParser().parseFromString(text, "application/xml");
// Any namespace prefix: some tools write <x:row> instead of <row>.
const children = (parent: Element | Document, tag: string) => Array.from(parent.getElementsByTagNameNS("*", tag));

// "BC12" -> 54 (zero-based column of the cell reference).
function columnIndex(ref: string): number {
  let column = 0;
  for (const ch of ref.replace(/\d+/g, "")) column = column * 26 + (ch.charCodeAt(0) - 64);
  return column - 1;
}

export async function readFirstSheet(file: Blob): Promise<SheetRow[]> {
  const view = new DataView(await file.arrayBuffer());
  const entries = readCentralDirectory(view);
  const text = async (name: string) => {
    const entry = entries.get(name);
    return entry ? readEntry(view, entry) : null;
  };

  // The first sheet in the workbook's own order, wherever its file is.
  const workbook = xml((await text("xl/workbook.xml")) ?? "<workbook/>");
  // The sheet's relationship id is r:id, in the transitional or the strict namespace.
  const firstSheet = children(workbook, "sheet")[0];
  const relId = firstSheet ? Array.from(firstSheet.attributes).find((a) => a.localName === "id" && a.namespaceURI)?.value : undefined;
  const rels = xml((await text("xl/_rels/workbook.xml.rels")) ?? "<Relationships/>");
  const target = children(rels, "Relationship").find((r) => r.getAttribute("Id") === relId)?.getAttribute("Target");
  const sheetPath = target ? (target.startsWith("/") ? target.slice(1) : `xl/${target}`) : "xl/worksheets/sheet1.xml";
  const sheetText = await text(sheetPath);
  if (!sheetText) throw new Error("The Excel file has no worksheet.");

  const sharedText = await text("xl/sharedStrings.xml");
  const shared = sharedText
    ? children(xml(sharedText), "si").map((si) => children(si, "t").map((t) => t.textContent ?? "").join(""))
    : [];

  return children(xml(sheetText), "row").map((row, index) => {
    const cells: string[] = [];
    let column = 0;
    for (const cell of children(row, "c")) {
      // A cell may leave out its reference; it then follows the one before.
      const ref = cell.getAttribute("r");
      if (ref) column = columnIndex(ref);
      const type = cell.getAttribute("t");
      const raw = type === "inlineStr" ? children(cell, "t").map((t) => t.textContent ?? "").join("") : children(cell, "v")[0]?.textContent ?? "";
      cells[column] = type === "s" ? (shared[Number(raw)] ?? "") : raw;
      column += 1;
    }
    return { rowNumber: Number(row.getAttribute("r")) || index + 1, cells: Array.from(cells, (value) => value ?? "") };
  });
}
