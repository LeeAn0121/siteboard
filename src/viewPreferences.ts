// Store display options only. Some installed WebViews have DOM storage disabled.
const memory=new Map<string,string>();
type Option="recent"|"layout"|"siteOrder"|"shortcuts.v1"|"size";
function read(key:string){
  try{return localStorage.getItem(key)}
  catch{
    try{
      const prefix=key+"=";
      const pair=document.cookie.split("; ").find(s=>s.startsWith(prefix));
      return pair?decodeURIComponent(pair.slice(prefix.length)):null;
    }catch{return null}
  }
}
export function preference(option:Option){
  const key="siteboard."+option;
  return memory.get(key)??read(key);
}
export function setPreference(option:Option,value:string){
  const key="siteboard."+option;
  memory.set(key,value);
  try{localStorage.setItem(key,value)}
  catch{
    if(location.hostname==="appassets.androidplatform.net"){
      try{document.cookie=key+"="+encodeURIComponent(value)+"; Max-Age=31536000; Path=/; Secure; SameSite=Strict"}catch{}
    }
  }
  return read(key)===value;
}
export function applyTextSize(){
  const size=preference("size");
  document.documentElement.style.fontSize=size==="115"||size==="130"?size+"%":"";
}
