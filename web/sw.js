const version="siteboard-282406916ed831af";const assets=["studio.js","office.js","studio.css","index.html","browser.js","browser.css","manifest.webmanifest","icon-512.png","icon-192.png","PretendardVariable.woff2","preview-site.jpg","preview-2.jpg","preview-3.jpg","preview-4.jpg","preview-5.jpg"];
const base = self.registration.scope;
const staticUrls = new Set(assets.map(file => new URL(file,base).href));
self.addEventListener("install",event=>{
  event.waitUntil(caches.open(version).then(cache=>cache.addAll(
    [...staticUrls].map(url=>new Request(url,{cache:"reload"}))
  )));
});
self.addEventListener("activate",event=>{
  event.waitUntil((async()=>{
    for(const key of await caches.keys()){
      if(/^siteboard-[0-9a-f]{16}$/.test(key) && key!==version) await caches.delete(key);
    }
    await self.clients.claim();
  })());
});
self.addEventListener("fetch",event=>{
  const request=event.request;
  if(request.method!=="GET")return;
  const url=new URL(request.url);
  if(url.origin!==location.origin)return;
  url.hash="";
  if(request.mode==="navigate" && [base,base+"index.html"].includes(url.origin+url.pathname)){
    url.href=base+"index.html";
  }
  if(!staticUrls.has(url.href))return;
  event.respondWith(caches.open(version).then(cache=>cache.match(url.href)).then(hit=>hit || fetch(request)));
});
