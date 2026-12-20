/* Small OOXML exporter. Reports contain native text, numbers and table cells. */
const reportEncoder = new TextEncoder();
const reportXml = (value) => String(value ?? "").replace(/[\x00-\x08\x0B\x0C\x0E-\x1F\uFFFE\uFFFF]/g, "")
    .replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&apos;" })[c]);

function reportZip(files) {
    const local = [], directory = [];
    let offset = 0, directorySize = 0;
    function header(size, fields) {
        const bytes = new Uint8Array(size);
        const view = new DataView(bytes.buffer);
        for (const [at, width, value] of fields) {
            if (width === 2) view.setUint16(at, value, true);
            else view.setUint32(at, value, true);
        }
        return bytes;
    }
    for (const [path, xml] of Object.entries(files)) {
        const name = reportEncoder.encode(path), data = reportEncoder.encode(xml);
        let crc = -1;
        for (const byte of data) {
            crc ^= byte;
            for (let bit = 0; bit < 8; bit++) crc = (crc >>> 1) ^ ((crc & 1) ? 0xedb88320 : 0);
        }
        crc ^= -1;
        local.push(header(30, [[0,4,0x04034b50],[4,2,20],[12,2,33],[14,4,crc],
            [18,4,data.length],[22,4,data.length],[26,2,name.length]]), name, data);
        directory.push(header(46, [[0,4,0x02014b50],[4,2,20],[6,2,20],[14,2,33],[16,4,crc],
            [20,4,data.length],[24,4,data.length],[28,2,name.length],[42,4,offset]]), name);
        offset += 30 + name.length + data.length;
        directorySize += 46 + name.length;
    }
    const count = Object.keys(files).length;
    return [...local, ...directory, header(22, [[0,4,0x06054b50],[8,2,count],[10,2,count],
        [12,4,directorySize],[16,4,offset]])];
}

function reportPackage(type, title, date, groups) {
    const rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    const pkg = "http://schemas.openxmlformats.org/package/2006/relationships";
    const word = type === "docx";
    const warehouse = title === "Warehouse Inventory report";
    const currency = warehouse ? "AFN" : "AFG";
    const prefix = word ? "word" : "xl";
    const main = word ? "word/document.xml" : "xl/workbook.xml";
    const mime = "application/vnd.openxmlformats-officedocument." + (word ? "wordprocessingml" : "spreadsheetml");
    const links = (entries) => '<Relationships xmlns="' + pkg + '">' + entries.map(([id, kind, target]) =>
        '<Relationship Id="' + id + '" Type="' + rel + '/' + kind + '" Target="' + target + '"/>').join("") + "</Relationships>";
    const files = { "_rels/.rels": links([["rId1", "officeDocument", main]]) };
    const overrides = [[main, mime + "." + (word ? "document" : "sheet") + ".main+xml"]];
    if (word) {
        const p = (value, size = 18, bold = false) => '<w:p><w:r><w:rPr>' + (bold ? '<w:b/>' : '') +
            '<w:sz w:val="' + size + '"/></w:rPr><w:t xml:space="preserve">' + reportXml(value) + '</w:t></w:r></w:p>';
        const table = (rows) => '<w:tbl><w:tblPr><w:tblW w:w="0" w:type="auto"/><w:tblBorders>' +
            ["top","left","bottom","right","insideH","insideV"].map(side =>
                '<w:' + side + ' w:val="single" w:sz="4" w:color="D3DFEB"/>').join("") +
            '</w:tblBorders></w:tblPr><w:tblGrid>' + rows[0].map(() => '<w:gridCol w:w="' +
                Math.floor(14300 / rows[0].length) + '"/>').join("") + '</w:tblGrid>' +
            rows.map((row, i) => '<w:tr><w:trPr><w:cantSplit/>' + (i === 0 ? '<w:tblHeader/>' : '') +
                '</w:trPr>' + row.map(value => '<w:tc><w:tcPr>' +
                (i === 0 ? '<w:shd w:fill="E2EDF9"/>' : '') + '</w:tcPr>' + p(value, warehouse ? 14 : 18, i === 0) +
                '</w:tc>').join("") + '</w:tr>').join("") + '</w:tbl>';
        files[main] = '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>' +
            p(title, 38, true) + p(date, 20) + p("Monetary amounts in " + currency, 20) +
            groups.map(([label, rows]) => p(label, 28, true) + (rows.length > 1 ? table(rows) : p("No records found."))).join("") +
            '<w:sectPr><w:pgSz w:w="15840" w:h="12240" w:orient="landscape"/><w:pgMar w:top="720" w:right="720" w:bottom="720" w:left="720"/></w:sectPr></w:body></w:document>';
    } else {
        const ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
        const sheets = groups.map((_, i) => ["rId" + (i + 1), "worksheet", "worksheets/sheet" + (i + 1) + ".xml"]);
        files[main] = '<workbook xmlns="' + ns + '" xmlns:r="' + rel + '"><sheets>' +
            groups.map(([label], i) => '<sheet name="' + reportXml((i + 1) + " " + label.replace(/[\\/?*\[\]:]/g, "").slice(0, 26).replace(/'+$/g, "")) +
                '" sheetId="' + (i + 1) + '" r:id="rId' + (i + 1) + '"/>').join("") + '</sheets></workbook>';
        files[prefix + "/_rels/workbook.xml.rels"] = links([...sheets, ["styles", "styles", "styles.xml"]]);
        overrides.push(["xl/styles.xml", mime + ".styles+xml"]);
        files["xl/styles.xml"] = '<styleSheet xmlns="' + ns + '"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFE2EDF9"/><bgColor indexed="64"/></patternFill></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf/></cellStyleXfs><cellXfs count="2"><xf xfId="0"/><xf xfId="0" fontId="1" fillId="2" applyFont="1" applyFill="1"/></cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>';
        groups.forEach(([label, rows], i) => {
            const path = "xl/" + sheets[i][2];
            overrides.push([path, mime + ".worksheet+xml"]);
            const data = [[title], [date], ["Monetary amounts in " + currency], [label], [],
                ...(rows.length > 1 ? rows : [["No records found."]])];
            files[path] = '<worksheet xmlns="' + ns + '"><sheetViews><sheetView workbookViewId="0"><pane ySplit="6" topLeftCell="A7" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews><cols><col min="1" max="' +
                Math.max(1, rows[0]?.length ?? 0) + '" width="24" customWidth="1"/></cols><sheetData>' +
                data.map((row, j) => '<row r="' + (j + 1) + '">' + row.map(value => {
                    const style = j === 0 || j === 5 ? ' s="1"' : "";
                    return typeof value === "number" && Number.isFinite(value)
                        ? '<c' + style + '><v>' + value + '</v></c>'
                        : '<c t="inlineStr"' + style + '><is><t xml:space="preserve">' + reportXml(value) + '</t></is></c>';
                }).join("") + '</row>').join("") + '</sheetData></worksheet>';
        });
    }
    files["[Content_Types].xml"] = '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">' +
        '<Default Extension="rels" ContentType="' + mime.replace(/(wordprocessingml|spreadsheetml)$/, "package") + '.relationships+xml"/>' +
        '<Default Extension="xml" ContentType="application/xml"/>' +
        overrides.map(([path, content]) => '<Override PartName="/' + path + '" ContentType="' + content + '"/>').join("") + '</Types>';
    // Relationship parts use the Open Packaging Conventions media type.
    files["[Content_Types].xml"] = files["[Content_Types].xml"].replace(
        "application/vnd.openxmlformats-officedocument.package.relationships+xml",
        "application/vnd.openxmlformats-package.relationships+xml");
    return { files, mime: mime + "." + (word ? "document" : "sheet") };
}

function reportActions(parent, title, result, period = "") {
    const sections = Array.isArray(result) ? { records: result } : result;
    const groups = Object.entries(sections).map(([key, value]) => {
        const rows = Array.isArray(value) ? value : [value];
        const columns = Object.keys(rows[0] ?? {});
        return [heading(key), [columns.map(column => title === "Warehouse Inventory report" && column === "product_id"
            ? "Product ID" : heading(column)), ...rows.map(row => columns.map(column => row[column]))]];
    });
    if (!groups.length) groups.push(["Records", [[]]]);
    const date = "Generated " + new Date().toLocaleString("en-GB", { timeZone: "Asia/Kabul" }) +
        " (Kabul time)" + (period ? " | Period: " + period : "");
    const actions = node("div", undefined, "toolbar no-print");
    for (const [type, label] of [["docx", "Download Word"], ["xlsx", "Download Excel"]]) {
        const download = button(label, () => {
            const { files, mime } = reportPackage(type, title, date, groups);
            const url = URL.createObjectURL(new Blob(reportZip(files), { type: mime }));
            const link = node("a");
            link.href = url;
            link.download = (title.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "inventory-report") + "." + type;
            link.click();
            setTimeout(() => URL.revokeObjectURL(url), 1000);
        });
        download.dataset.reportFormat = type;
        actions.append(download);
    }
    parent.prepend(actions);
}
