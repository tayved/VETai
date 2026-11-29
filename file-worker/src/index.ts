 /**
 * File Worker (R2 yok)
 * Excel, gerçek DOCX Word, CSV, HTML dosya oluşturma — içerik base64 olarak döner.
 */
import { strToU8, zipSync } from "fflate";

interface Env {
  AI: Ai;
}

function escapeXml(value: unknown): string {
  return String(value ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&apos;");
}

function safeFilename(value: unknown): string {
  const cleaned = String(value ?? "VT-AI")
    .trim()
    .replace(/[\\/:*?"<>|]/g, "_")
    .replace(/\.+$/g, "")
    .slice(0, 80);
  return cleaned || "VT-AI";
}

function safeSheetName(value: unknown, index: number): string {
  const cleaned = String(value ?? `Sayfa${index + 1}`)
    .replace(/[:\\/?*\[\]]/g, "_")
    .trim()
    .slice(0, 31);
  return cleaned || `Sayfa${index + 1}`;
}

function generateCSV(data: string[][]): string {
  return data
    .map((row) =>
      row
        .map((cell) => {
          const escaped = String(cell).replace(/"/g, '""');
          return /[",\n]/.test(escaped) ? `"${escaped}"` : escaped;
        })
        .join(","),
    )
    .join("\n");
}

function generateExcelXML(sheets: { name: string; data: string[][] }[]): string {
  const worksheetXML = sheets
    .map(
      (sheet) => `
    <Worksheet ss:Name="${escapeXml(safeSheetName(sheet.name, 0))}">
      <Table>
        ${sheet.data
          .map(
            (row) =>
              `<Row>${row
                .map((cell) => `<Cell><Data ss:Type="String">${escapeXml(cell)}</Data></Cell>`)
                .join("")}</Row>`,
          )
          .join("")}
      </Table>
    </Worksheet>`,
    )
    .join("");

  return `<?xml version="1.0"?>
<?mso-application progid="Excel.Sheet"?>
<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet"
 xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
  ${worksheetXML}
</Workbook>`;
}

function base64FromBytes(bytes: Uint8Array): string {
  let binary = "";
  const chunkSize = 0x8000;
  for (let i = 0; i < bytes.length; i += chunkSize) {
    binary += String.fromCharCode(...bytes.subarray(i, Math.min(i + chunkSize, bytes.length)));
  }
  return btoa(binary);
}

function generateWordDocx(title: string, paragraphs: string[]): Uint8Array {
  const allParagraphs = [
    `<w:p><w:pPr><w:pStyle w:val="Title"/></w:pPr><w:r><w:t xml:space="preserve">${escapeXml(title)}</w:t></w:r></w:p>`,
    ...(Array.isArray(paragraphs) ? paragraphs : []).map((paragraph) =>
      `<w:p><w:pPr><w:spacing w:after="240"/></w:pPr><w:r><w:t xml:space="preserve">${escapeXml(paragraph)}</w:t></w:r></w:p>`,
    ),
  ].join("");

  const documentXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>${allParagraphs}<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr></w:body>
</w:document>`;

  const contentTypes = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>`;
  const relationships = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>`;
  const styles = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:rPr><w:rFonts w:ascii="Arial" w:hAnsi="Arial"/><w:sz w:val="22"/></w:rPr></w:style>
  <w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:rPr><w:b/><w:sz w:val="32"/></w:rPr></w:style>
</w:styles>`;

  return zipSync({
    "[Content_Types].xml": strToU8(contentTypes),
    "_rels/.rels": strToU8(relationships),
    "word/document.xml": strToU8(documentXml),
    "word/styles.xml": strToU8(styles),
  });
}

function generateHTMLReport(title: string, sections: { heading: string; content: string }[]): string {
  const safeTitle = escapeXml(title);
  const sectionsHTML = (Array.isArray(sections) ? sections : [])
    .map((section) => `<section><h2>${escapeXml(section.heading)}</h2><div>${section.content}</div></section>`)
    .join("\\n");

  return `<!DOCTYPE html>
<html lang="tr">
<head>
  <meta charset="utf-8">
  <title>${safeTitle}</title>
  <style>
    body { font-family: Arial, sans-serif; max-width: 800px; margin: 40px auto; padding: 20px; }
    h1 { color: #F38020; }
    section { margin-bottom: 24px; }
  </style>
</head>
<body>
  <h1>${safeTitle}</h1>
  ${sectionsHTML}
</body>
</html>`;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname;

    if (request.method === "OPTIONS") {
      return new Response(null, {
        headers: {
          "Access-Control-Allow-Origin": "*",
          "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
          "Access-Control-Allow-Headers": "Content-Type",
        },
      });
    }

    try {
      // --- Excel/CSV Dosyası Oluştur ---
      if (path === "/excel" && request.method === "POST") {
        const { filename, sheets, format } = await request.json() as {
          filename: string;
          sheets: { name: string; data: string[][] }[];
          format?: "csv" | "xml";
        };

        const fileFormat = format ?? "csv";
        let content: string;
        let contentType: string;
        let ext: string;

        if (fileFormat === "csv") {
          content = generateCSV(sheets?.[0]?.data ?? []);
          contentType = "text/csv";
          ext = "csv";
        } else {
          content = generateExcelXML(sheets);
          contentType = "application/vnd.ms-excel";
          ext = "xls";
        }

        const base64 = binaryContent ? base64FromBytes(binaryContent) : btoa(unescape(encodeURIComponent(content)));

        return Response.json({
          success: true,
          filename: `${safeFilename(filename)}.${ext}`,
          contentType,
          content: base64,
          message: `${fileFormat.toUpperCase()} dosyası oluşturuldu`,
        });
      }

      // --- Word Dosyası Oluştur ---
      if (path === "/word" && request.method === "POST") {
        const { filename, title, paragraphs } = await request.json() as {
          filename: string;
          title: string;
          paragraphs: string[];
        };

        const bytes = generateWordDocx(title, paragraphs);
        const base64 = base64FromBytes(bytes);

        return Response.json({
          success: true,
          filename: `${safeFilename(filename)}.docx`,
          contentType: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
          content: base64,
          message: "Word belgesi (DOCX) oluşturuldu",
        });
      }

      // --- HTML Rapor Oluştur ---
      if (path === "/report" && request.method === "POST") {
        const { filename, title, sections } = await request.json() as {
          filename: string;
          title: string;
          sections: { heading: string; content: string }[];
        };

        const content = generateHTMLReport(title, sections);
        const base64 = btoa(unescape(encodeURIComponent(content)));

        return Response.json({
          success: true,
          filename: `${safeFilename(filename)}.html`,
          contentType: "text/html",
          content: base64,
          message: "HTML rapor oluşturuldu",
        });
      }

      // --- AI ile İçerik Oluşturup Dosya Yap ---
      if (path === "/ai-generate" && request.method === "POST") {
        const { filename, topic, fileType, instructions } = await request.json() as {
          filename: string;
          topic: string;
          fileType: "excel" | "word" | "csv" | "html";
          instructions?: string;
        };

        const systemPrompt = `Sen bir içerik üreticisin. Verilen konu hakkında ${fileType} formatında içerik üret.
İçeriği JSON formatında döndür:
- Excel/CSV için: { "sheets": [{ "name": "Sayfa1", "data": [["Sütun1","Sütun2"], ["değer1","değer2"]] }] }
- Word için: { "title": "Başlık", "paragraphs": ["paragraf1", "paragraf2"] }
- HTML için: { "title": "Başlık", "sections": [{ "heading": "Bölüm", "content": "<p>içerik</p>" }] }`;

        const aiResult = await env.AI.run("@cf/meta/llama-3.3-70b-instruct-fp8-fast", {
          messages: [
            { role: "system", content: systemPrompt },
            { role: "user", content: `Konu: ${topic}\nTalimat: ${instructions ?? "Detaylı içerik üret"}` },
          ],
        }) as { response?: string };

        let parsed: Record<string, unknown>;
        try {
          parsed = JSON.parse(aiResult.response ?? "{}");
        } catch {
          return Response.json({ error: "AI cevabı parse edilemedi", raw: aiResult.response }, { status: 500 });
        }

        let content: string;
        let contentType: string;
        let ext: string;
        let binaryContent: Uint8Array | null = null;

        if (fileType === "csv" || fileType === "excel") {
          const sheets = (parsed.sheets as { name: string; data: string[][] }[]) ?? [{ name: "Sayfa1", data: [["İçerik"]] }];
          if (fileType === "csv") {
            content = generateCSV(sheets?.[0]?.data ?? []);
            contentType = "text/csv";
            ext = "csv";
          } else {
            content = generateExcelXML(sheets);
            contentType = "application/vnd.ms-excel";
            ext = "xls";
          }
        } else if (fileType === "word") {
          binaryContent = generateWordDocx(
            (parsed.title as string) ?? topic,
            (parsed.paragraphs as string[]) ?? ["İçerik bulunamadı"],
          );
          content = "";
          contentType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
          ext = "docx";
        } else {
          content = generateHTMLReport(
            (parsed.title as string) ?? topic,
            (parsed.sections as { heading: string; content: string }[]) ?? [],
          );
          contentType = "text/html";
          ext = "html";
        }

        const base64 = btoa(unescape(encodeURIComponent(content)));

        return Response.json({
          success: true,
          filename: `${safeFilename(filename)}.${ext}`,
          contentType,
          content: base64,
          fileType,
          message: `AI tarafından ${fileType} dosyası oluşturuldu`,
        });
      }

      // --- Sağlık ---
      if (path === "/health") {
        return Response.json({ status: "ok", worker: "file-worker" });
      }

      return Response.json({ error: "Geçersiz endpoint" }, { status: 404 });
    } catch (err) {
      return Response.json(
        { error: err instanceof Error ? err.message : "Bilinmeyen hata" },
        { status: 500 },
      );
    }
  },
};
