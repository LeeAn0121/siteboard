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
  const metadata =
    name === "index"
      ? '<meta name="workspace-version" content="2"><meta name="siteboard-release" content="web-14">'
      : '<meta name="siteboard-page" content="forms"><meta name="siteboard-release" content="web-14">';
  const html = `<!doctype html>
<html lang="ko"><head><meta charset="utf-8">
<meta name="siteboard-api" content="1">${metadata}
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="light dark">
<title>사이트보드</title><style>${appearance}
${css}</style></head>
<body><div id="app"></div><script>${script.text.replace(/<\/script/gi, "<\\/script")}</script></body></html>
`;
  if (Buffer.byteLength(html) > 512 * 1024) {
    throw new Error(`${name} exceeds the Android WebView download limit`);
  }
  await writeFile(`web/${name}.html`, html);
}
