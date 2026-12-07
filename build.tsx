import { renderToStaticMarkup } from "react-dom/server";
import { build, transform } from "esbuild";
import { readFile, writeFile } from "node:fs/promises";

const pages = ["index", "forms"] as const;
type Page = (typeof pages)[number];

function Document({ page, styles, script }: { page: Page; styles: string; script: string }) {
  return (
    <html lang="ko">
      <head>
        <meta charSet="utf-8" />
        <meta name="siteboard-api" content="1" />
        {page === "index"
          ? <meta name="workspace-version" content="2" />
          : <meta name="siteboard-page" content="forms" />}
        <meta name="siteboard-release" content="web-31" />
        <meta name="viewport" content="width=device-width,initial-scale=1" />
        <meta name="color-scheme" content="light dark" />
        <title>사이트보드</title>
        <style dangerouslySetInnerHTML={{ __html: styles }} />
      </head>
      <body>
        <div id="app" />
        <script dangerouslySetInnerHTML={{ __html: script }} />
      </body>
    </html>
  );
}

async function buildPage(name: Page) {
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

  const [appearance, css, fontScript] = await Promise.all([
    readFile("src/appearance.css", "utf8"),
    readFile(`src/${name}.css`, "utf8"),
    name === "forms" ? loadComposerFonts() : "",
  ]);
  const styles = await transform(`${appearance}\n${css}`, { loader: "css", minifyWhitespace: true, target: "chrome105" });
  const markup = renderToStaticMarkup(
    <Document page={name} styles={styles.code} script={fontScript + script.text.replace(/<\/script/gi, "<\\/script")} />,
  );
  // The installed Android clients check these exact HTML metadata tags.
  const compatibleMarkup = markup.replace(/<meta (name="(?:siteboard-api|workspace-version|siteboard-page|siteboard-release)" content="[^"]+")\/>/g, "<meta $1>");
  const html = `<!doctype html>\n${compatibleMarkup}\n`;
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


Promise.all(pages.map(buildPage)).catch((error: unknown) => {
  console.error(error);
  process.exitCode = 1;
});
