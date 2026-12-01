import { build } from "esbuild";
import { readFile, writeFile } from "node:fs/promises";

for (const name of ["index", "forms"]) {
  const {
    outputFiles: [script],
  } = await build({
    entryPoints: [`src/${name}.tsx`],
    bundle: true,
    minify: true,
    format: "iife",
    jsx: "automatic",
    target: "chrome105",
    charset: "utf8",
    legalComments: "inline",
    define: { "process.env.NODE_ENV": '"production"' },
    write: false,
  });

  const appearance = await readFile("src/appearance.css", "utf8");
  const css = await readFile(`src/${name}.css`, "utf8");
  const fontScript = name === "forms" ? await loadComposerFonts() : "";
  const metadata =
    name === "index"
      ? '<meta name="workspace-version" content="2"><meta name="siteboard-release" content="web-16">'
      : '<meta name="siteboard-page" content="forms"><meta name="siteboard-release" content="web-16">';
  const html = `<!doctype html>
<html lang="ko"><head><meta charset="utf-8">
<meta name="siteboard-api" content="1">${metadata}
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="light dark">
<title>사이트보드</title><style>${appearance}
${css}</style></head>
<body><div id="app"></div><script>${fontScript}${script.text.replace(/<\/script/gi, "<\\/script")}</script></body></html>
`;
  if (Buffer.byteLength(html) > 512 * 1024) {
    throw new Error(`${name} exceeds the Android WebView download limit (${Buffer.byteLength(html)} bytes)`);
  }
  await writeFile(`web/${name}.html`, html);
}


async function loadComposerFonts() {
  const faces = [
    ["Siteboard Inter", "src/fonts/SiteboardLatin.woff2", "U+0020-007E"],
    ["Siteboard Korean", "src/fonts/SiteboardKorean.woff2", "U+1100-11FF,U+3130-318F,U+AC00-D7AF"],
  ];
  const packed = await Promise.all(faces.map(async ([name, path, range]) => [name, (await readFile(path)).toString("base64"), range]));
  const notices = await Promise.all(["src/fonts/Pretendard-OFL.txt", "src/fonts/Inter-OFL.txt"].map(path => readFile(path, "utf8")));
  return `/* ${notices.join("\n").replace(/[ \t]+$/gm, "").replace(/\*\//g, "* /")} */

(() => { if (!document.fonts || !window.FontFace) return;
for (const [name, data, unicodeRange] of ${JSON.stringify(packed)}) {
  const bytes = Uint8Array.from(atob(data), char => char.charCodeAt(0));
  new FontFace(name, bytes, {weight:name === "Siteboard Korean" ? "400" : "100 900", unicodeRange}).load()
    .then(face => document.fonts.add(face)).catch(() => {});
}})();`;
}
