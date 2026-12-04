export function readSiteboardCsv(text: string) {
  const rows: string[][] = [];
  let row: string[] = [];
  // Each match consumes one CSV cell and its delimiter. Quoted cells can include
  // line breaks, commas, and escaped quotes.
  const cells = /(?:"((?:[^"]|"")*)"|([^",\r\n]*))([,\r\n]|$)/gy;
  const source = text.replace(/^\uFEFF/, "").replace(/(?:\r\n|\n|\r)$/, "");
  let offset = 0;
  while (offset < source.length) {
    cells.lastIndex = offset;
    const match = cells.exec(source);
    if (!match || cells.lastIndex === offset) throw new Error("CSV 형식을 확인해 주세요.");
    offset = cells.lastIndex;
    const [, quoted, plain, delimiter] = match;
    row.push(quoted === undefined ? plain : quoted.replace(/""/g, '"'));
    if (delimiter === ",") {
      if (offset < source.length) continue;
      row.push("");
    }
    if (delimiter === "\r" && source[offset] === "\n") offset++;
    if (row.some(value => value !== "")) rows.push(row);
    row = [];
  }
  const columns = rows.shift()?.map(label => label.trim()) ?? [];
  const dateColumn = columns.lastIndexOf("등록일");
  if (columns[0] !== "ID" || dateColumn < 2 || dateColumn >= columns.length) {
    throw new Error("사이트보드 앱에서 내보낸 기록 CSV 파일을 선택해 주세요.");
  }
  if (rows.some(values => values.length !== columns.length || !/^\d+$/.test(values[0]) || !values[dateColumn])) {
    throw new Error("일부 행의 ID, 날짜 또는 열 수가 올바르지 않습니다.");
  }
  const gpsColumn = columns.lastIndexOf("위치(GPS)", dateColumn);
  const fieldEnd = gpsColumn >= 0 ? gpsColumn : dateColumn;
  return { columns, rows, dateColumn, siteColumns: columns.slice(1, fieldEnd) };
}
