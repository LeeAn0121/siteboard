import {bitmap,canvas,photo,type Item} from "./media"
// Spatial colour histograms and edge features for a small local nearest-neighbour model.
async function vector(file:Blob){
 const g=canvas(48,48).getContext("2d")!
 g.drawImage(await bitmap(file,160),0,0,48,48)
 const a=g.getImageData(0,0,48,48).data,v=new Float32Array(9*9)
 for(let y=0;y<48;y++)for(let x=0;x<48;x++){
  const n=(y*48+x)*4,i=(Math.floor(y/16)*3+Math.floor(x/16))*9
  for(let c=0;c<3;c++)v[i+c]+=a[n+c]/255
  v[i+3+(a[n+1]>>6)]++
  if(x)v[i+7]+=Math.abs(a[n+1]-a[n-3])/100
  if(y)v[i+8]+=Math.abs(a[n+1]-a[n-191])/100
 }
 return v
}
export async function recommend(file:Blob,posts:Item[]){
 const target=await vector(file)
 const ranks:{caption:string;score:number}[]=[]
 for(const p of posts.filter(p=>p.description?.trim()).slice(0,60)){
  try{
   const a=await vector(await photo(p))
   ranks.push({caption:p.description!,score:Math.sqrt(a.reduce((sum,x,i)=>sum+(x-target[i])**2,0))})
  }catch{continue}
 }
 return [...new Set(ranks.sort((a,b)=>a.score-b.score).map(r=>r.caption))].slice(0,3)
}
