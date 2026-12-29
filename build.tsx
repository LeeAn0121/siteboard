import { renderToStaticMarkup } from "react-dom/server";
import { build, transform } from "esbuild";
import { copyFile, readFile, writeFile } from "node:fs/promises";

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
        <meta name="siteboard-release" content="web-38" />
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

  const components = ["global", "UnstyledButton", "Input", "Button", "Paper", "InlineInput", "Switch"];
  if (name === "index") components.push("Badge");
  const [appearance, css, fontScript, componentStyles] = await Promise.all([
    readFile("src/appearance.css", "utf8"),
    readFile(`src/${name}.css`, "utf8"),
    loadFont(),
    Promise.all(components.map(component => readFile(`node_modules/@mantine/core/styles/${component}.css`, "utf8"))),
  ]);
  const styles = await transform(`${componentStyles.join("\n")}\n${appearance}\n${css}`, { loader: "css", minify: true, target: "chrome105" });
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


// Offline WebViews receive the Pretendard subset and its license in each HTML file.
async function loadFont() {
  const [font, license, iconLicense, mantineLicense] = await Promise.all([
    readFile("src/fonts/SiteboardUI.woff2"),
    readFile("src/fonts/Pretendard-OFL.txt", "utf8"),
    readFile("node_modules/@tabler/icons-react/LICENSE", "utf8"),
    readFile("node_modules/@mantine/core/LICENSE", "utf8"),
  ]);
  return `/* ${[license, iconLicense, mantineLicense].join("\n").replace(/\*\//g, "* /")} */
if (window.FontFace) {
  const bytes = Uint8Array.from(atob("${font.toString('base64')}"), c => c.charCodeAt(0));
  document.fonts.add(new FontFace("Siteboard UI", bytes, { display: "swap" }));
}
`;
}

Promise.all([
  ...pages.map(buildPage),
  copyFile("node_modules/pretendard/dist/web/variable/woff2/PretendardVariable.woff2", "web/PretendardVariable.woff2"),
]).catch((error: unknown) => {
  console.error(error);
  process.exitCode = 1;
});
