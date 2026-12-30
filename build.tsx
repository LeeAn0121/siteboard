import { createHash } from "node:crypto";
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
        <meta name="siteboard-release" content="web-56" />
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

async function compile(name: Page, browser: boolean) {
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
    define: { __BROWSER__: String(browser), "process.env.NODE_ENV": '"production"' },
    write: false,
  });

  return script.text;
}

async function buildPage(name: Page) {
  const native = await compile(name,false);
  const script = name === "forms" ? native : `
if (location.hostname === "appassets.androidplatform.net") {
${native}
} else {
  for(const [rel,file] of [["stylesheet","browser.css"],["manifest","manifest.webmanifest"],["icon","icon-512.png"]]){
    const link=document.createElement("link");
    link.rel=rel;link.href="./"+file;document.head.append(link);
  }
  const script=document.createElement("script");
  script.src="./browser.js";
  script.onerror=()=>{document.getElementById("app").textContent="화면을 불러오지 못했습니다. 연결을 확인하고 새로고침해 주세요."};
  document.body.append(script);
}`;
  const components = ["global", "UnstyledButton", ...(name==="forms" ? ["Input"] : []), "Button", "Paper", "InlineInput", "Switch"];
  const [appearance, css, fontScript, componentStyles] = await Promise.all([
    readFile("src/appearance.css", "utf8"),
    readFile(`src/${name}.css`, "utf8"),
    loadFont(),
    Promise.all(components.map(component => readFile(`node_modules/@mantine/core/styles/${component}.css`, "utf8"))),
  ]);
  const styles = await transform(`${componentStyles.join("\n")}\n${appearance}\n${css}`, { loader: "css", minify: true, target: "chrome105" });
  const markup = renderToStaticMarkup(
    <Document page={name} styles={styles.code} script={fontScript + script.replace(/<\/script/gi, "<\\/script")} />,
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

async function buildBrowser() {
  for(const name of ["Studio","office"]){
    await build({entryPoints:["src/studio/"+name+(name==="Studio"?".tsx":".ts")],outfile:"web/"+name.toLowerCase()+".js",platform:"browser",format:"iife",charset:"utf8",minify:true,bundle:true,target:"chrome105",jsx:"automatic",legalComments:"inline",define:{"process.env.NODE_ENV":'"production"'}})
  }
  const script = await compile("index",true);
  // Only the browser editor and forms page render Mantine text inputs.
  const input=await readFile("node_modules/@mantine/core/styles/Input.css","utf8");
  const css=await transform(input,{loader:"css",minify:true,target:"chrome105"});
  await writeFile("web/browser.js",`document.head.prepend(Object.assign(document.createElement("style"),{textContent:${JSON.stringify(css.code)}}));\n`+script);
}
async function buildWorker() {
  const files=["studio.js","office.js","studio.css","index.html","browser.js","browser.css","manifest.webmanifest","icon-512.png","icon-192.png","PretendardVariable.woff2","preview-site.jpg",...([2,3,4,5].map(n=>"preview-"+n+".jpg"))];
  const hash=createHash("sha256");
  for(const file of files)hash.update(await readFile("web/"+file));
  const worker=await readFile("src/service-worker.js","utf8");
  await writeFile("web/sw.js", `const version="siteboard-${hash.digest("hex").slice(0,16)}";const assets=${JSON.stringify(files)};\n`+worker);
}
Promise.all([
  ...pages.map(buildPage),
  buildBrowser(),
  copyFile("node_modules/pretendard/dist/web/variable/woff2/PretendardVariable.woff2", "web/PretendardVariable.woff2"),
]).then(buildWorker).catch((error: unknown) => {
  console.error(error);
  process.exitCode = 1;
});
