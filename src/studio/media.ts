import type {Post} from "../index"
export type Item=Post & {group?:string;phase?:string}
export type Patch=Partial<Pick<Item,"description"|"location"|"memo"|"group"|"phase">>
export type Session={posts:Item[]; ids:number[]; site:string; patch?:(ids:number[],data:Patch)=>Promise<void>;importFiles?:(files:File[],info:Patch&{site:string})=>Promise<void>;close:()=>void}
export type Host={read:()=>string;update:(json:string)=>string;begin:(ext:string)=>void;append:(chunk:string)=>void;finish:()=>boolean;exit:()=>void}
declare global { interface Window { StudioHost?:Host; launchStudio?:(s:Session)=>void } }
export function canvas(w:number,h:number){
 const c=document.createElement("canvas");c.width=w;c.height=h;return c
}
export function jpeg(c:HTMLCanvasElement){
 return new Promise<Blob>((resolve,reject)=>c.toBlob(b=>b?resolve(b):reject(Error("이미지 변환 실패")),"image/jpeg",.93))
}
export async function photo(p:Item){
 if(p.loadPhoto)return p.loadPhoto(new AbortController().signal)
 const r=await fetch(window.StudioHost?"/original/"+p.id:p.id===1?"./preview-site.jpg":"./preview-"+p.id+".jpg")
 if(!r.ok)throw Error("사진을 불러올 수 없습니다. "+p.caption)
 return r.blob()
}
export async function bitmap(blob:Blob,size=1800){
 const img=await createImageBitmap(blob)
 const scale=Math.min(1,size/Math.max(img.width,img.height))
 const c=canvas(Math.max(1,Math.round(img.width*scale)),Math.max(1,Math.round(img.height*scale)))
 c.getContext("2d")!.drawImage(img,0,0,c.width,c.height);img.close()
 return c
}
export function fit(g:CanvasRenderingContext2D,c:HTMLCanvasElement,x:number,y:number,w:number,h:number){
 const s=Math.min(w/c.width,h/c.height)
 g.drawImage(c,x+(w-c.width*s)/2,y+(h-c.height*s)/2,c.width*s,c.height*s)
}
export async function save(blob:Blob,ext:string,name="사이트보드"){
 const host=window.StudioHost
 if(host){
  host.begin(ext)
  for(let off=0;off<blob.size;off+=49152){
   const bytes=new Uint8Array(await blob.slice(off,off+49152).arrayBuffer())
   host.append(btoa(String.fromCharCode(...bytes)))
  }
  if(!host.finish())throw Error("다운로드 폴더 저장 실패")
 }else{
  const a=document.createElement("a");a.href=URL.createObjectURL(blob)
  a.download=name+"_"+Date.now()+"."+ext;a.click();setTimeout(()=>URL.revokeObjectURL(a.href),60000)
 }
}
export function layout(items:Item[],count:number,overrides:Record<number,number>){
 const pages:Item[][]=[]
 for(let i=0;i<items.length;){
  const n=overrides[pages.length]||count
  pages.push(items.slice(i,i+n));i+=n
 }
 return pages
}
export type Options={title:string;company:string;logo:string;count:number;wide:boolean;date:boolean;location:boolean;memo:boolean;approval:boolean;overrides:Record<number,number>}
export const defaults:Options={title:"공사 사진대지",company:"",logo:"",count:2,wide:false,date:true,location:true,memo:true,approval:false,overrides:{}}
export function details(p:Item,o:Options){
 return [p.site,p.description||p.caption,p.group,p.phase,o.date&&p.date,o.location&&p.location,o.memo&&p.memo].filter(Boolean).join("  ·  ")
}
export async function renderPage(items:Item[],page:number,total:number,o:Options,load:(p:Item)=>Promise<Blob>){
 await document.fonts.ready
 const c=o.wide?canvas(1754,1240):canvas(1240,1754),g=c.getContext("2d")!
 const w=c.width,h=c.height
 g.fillStyle="white";g.fillRect(0,0,w,h)
 g.fillStyle="#152743";g.font="bold 43px Pretendard, sans-serif"
 if(o.logo)fit(g,await bitmap(await (await fetch(o.logo)).blob(),200),50,36,112,84)
 const left=o.logo?180:50
 g.fillText(o.title,left,78,w-left-420)
 g.font="24px Pretendard, sans-serif";g.fillText(o.company,left,117,w-left-420)
 if(o.approval) ["작성","검토","승인"].forEach((v,i)=>{const x=w-410+i*120;g.strokeRect(x,27,120,100);g.fillText(v,x+38,56)})
 g.fillRect(50,146,w-100,4)
 const n=o.overrides[page]||o.count
 const cols=n===1?1:n===4?2:o.wide?(n===6?3:n):n===6?2:1
 const cw=(w-100)/cols,ch=(h-245)/Math.ceil(n/cols)
 for(const [i,p] of items.entries()){
  const x=50+i%cols*cw,y=175+Math.floor(i/cols)*ch
  g.strokeStyle="#9caec2";g.strokeRect(x,y,cw,ch)
  const text=details(p,o)
  g.font="22px Pretendard, sans-serif"
  let line="",lines:string[]=[]
  for(const chr of text){if(g.measureText(line+chr).width>cw-36){lines.push(line);line=""}line+=chr}
  lines.push(line)
  const rows=Math.min(3,lines.length),height=ch-rows*30-44
  fit(g,await bitmap(await load(p),1700),x+14,y+14,cw-28,height)
  lines.slice(0,rows).forEach((l,k)=>g.fillText(l+(k===rows-1&&lines.length>rows?"…":""),x+16,y+height+46+k*30,cw-32))
 }
 g.textAlign="center";g.fillText((page+1)+" / "+total,w/2,h-26)
 return c
}
