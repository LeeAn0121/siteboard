import {useEffect,useRef,useState} from "react"
import {bitmap,canvas,jpeg,save,type Item} from "./media"

type Point=[number,number]
type Mark={tool:string;from:Point;to:Point;text:string;color:string;path:Point[]}
function draw(c:HTMLCanvasElement,m:Mark){
 const {tool,from:[x,y],to:[u,v],color,text}=m
 const g=c.getContext("2d")!,l=Math.min(x,u),t=Math.min(y,v),w=Math.abs(x-u),h=Math.abs(y-v)
 const size=Math.max(10,c.width*.035)
 if(tool==="회전"||tool==="자르기"){
   if(tool==="자르기"&&(w<16||h<16))return
   const tmp=canvas(c.width,c.height)
   tmp.getContext("2d")!.drawImage(c,0,0)
   if(tool==="회전"){
    c.width=tmp.height;c.height=tmp.width;g.save();g.translate(c.width,0);g.rotate(Math.PI/2);g.drawImage(tmp,0,0);g.restore()
   }else{c.width=w;c.height=h;g.drawImage(tmp,l,t,w,h,0,0,w,h)}
   return
 }
 g.save();g.strokeStyle=g.fillStyle=color;g.lineWidth=Math.max(2,size*.14);g.lineCap="round";g.lineJoin="round";g.beginPath()
 if(tool==="사각형")g.strokeRect(l,t,w,h)
 if(tool==="원"){g.ellipse(l+w/2,t+h/2,w/2,h/2,0,0,2*Math.PI);g.stroke()}
 if(tool==="화살표"){
  const a=Math.atan2(v-y,u-x)
  g.moveTo(x,y);g.lineTo(u,v)
  for(const delta of [-.52,.52]){g.moveTo(u,v);g.lineTo(u-size*Math.cos(a+delta),v-size*Math.sin(a+delta))}
  g.stroke()
 }
 if(tool==="펜"){g.moveTo(x,y);for(const [a,b] of m.path)g.lineTo(a,b);g.stroke()}
 if(tool==="모자이크"&&w>1&&h>1){
  const tmp=canvas(Math.max(1,w/18),Math.max(1,h/18));tmp.getContext("2d")!.drawImage(c,l,t,w,h,0,0,tmp.width,tmp.height)
  g.imageSmoothingEnabled=false;g.drawImage(tmp,l,t,w,h)
 }
 if(["글자","번호","보드"].includes(tool)){
   g.font="bold "+size+"px Pretendard, sans-serif";g.textBaseline="top"
   const rows=text.split("\n"),width=Math.min(c.width,Math.max(...rows.map(r=>g.measureText(r).width))+size*.65)
   const a=Math.max(0,Math.min(x,c.width-width)),b=Math.max(0,Math.min(y,c.height-size*(rows.length*1.3+.4)))
   g.fillStyle=tool==="번호"?color:"#10203bdb";g.fillRect(a,b,width,size*(rows.length*1.3+.4))
   g.fillStyle=tool==="글자"?color:"white"
   rows.forEach((r,i)=>g.fillText(r,a+size*.3,b+size*(.2+1.3*i),Math.max(1,width-size*.65)))
 }
 g.restore()
}
export function Editor({item,load,commit}:{item:Item;load:()=>Promise<Blob>;commit:(b:Blob)=>void}){
 const ref=useRef<HTMLCanvasElement>(null),base=useRef<HTMLCanvasElement | undefined>(undefined),pending=useRef<Mark | undefined>(undefined)
 const [marks,set]=useState<Mark[]>([]),[future,redo]=useState<Mark[]>([])
 const [tool,choose]=useState("화살표"),[color,tint]=useState("#ff4338"),[label,type]=useState("확인"),[msg,status]=useState("사진을 여는 중…")
 const [board,write]=useState([item.site,item.description||item.caption,item.location,item.date].filter(Boolean).join("\n"))
 function repaint(extra?:Mark){
  const c=ref.current,b=base.current;if(!c||!b)return
  c.width=b.width;c.height=b.height;c.getContext("2d")!.drawImage(b,0,0)
  marks.forEach(m=>draw(c,m))
  if(extra)draw(c,extra.tool==="자르기"?{...extra,tool:"사각형"}:extra)
 }
 useEffect(()=>{let live=true;load().then(b=>bitmap(b,4096)).then(c=>{if(live){base.current=c;repaint();status("")}}).catch(()=>status("사진을 열 수 없습니다."));return()=>{live=false}},[])
 useEffect(()=>repaint(),[marks])
 function point(e:React.PointerEvent<HTMLCanvasElement>):Point{
  const c=e.currentTarget,r=c.getBoundingClientRect()
  return [Math.min(c.width,Math.max(0,(e.clientX-r.left)*c.width/r.width)),Math.min(c.height,Math.max(0,(e.clientY-r.top)*c.height/r.height))]
 }
 function add(mark:Mark){set([...marks,mark]);redo([]);status("")}
 return <section>
 <div className="buttons">{["화살표","사각형","원","펜","글자","번호","모자이크","자르기","보드"].map(t=><button key={t} aria-pressed={t===tool} onClick={()=>choose(t)}>{t}</button>)}
 <input type="color" aria-label="표시 색상" value={color} onChange={e=>tint(e.target.value)}/></div>
 {tool==="글자"&&<input aria-label="표시할 글자" value={label} onChange={e=>type(e.target.value)}/>}
 {tool==="보드"&&<textarea aria-label="보드 문구" value={board} onChange={e=>write(e.target.value)}/>}
 <p>{["번호","글자","보드"].includes(tool)?"사진에서 넣을 곳을 누르세요.":"사진 위를 드래그하세요."} 원본은 유지됩니다.</p>
 <canvas className="editor" ref={ref} aria-label="사진 편집 영역" onPointerDown={e=>{
   if(!base.current||!e.isPrimary)return
   e.currentTarget.setPointerCapture(e.pointerId)
   pending.current={tool,from:point(e),to:point(e),path:[],color,text:tool==="번호"?String(marks.filter(m=>m.tool===tool).length+1):tool==="보드"?board:label}
 }} onPointerMove={e=>{const m=pending.current;if(m&&e.isPrimary){m.to=point(e);m.path.push(m.to);repaint(m)}}}
 onPointerUp={e=>{if(pending.current&&e.isPrimary){pending.current.to=point(e);add(pending.current);pending.current=undefined}}}
 onPointerCancel={()=>{pending.current=undefined;repaint()}}/>
 <div className="buttons">
 <button onClick={()=>add({tool:"회전",from:[0,0],to:[0,0],text:"",path:[],color})}>90° 회전</button>
 <button disabled={!marks.length} onClick={()=>{redo([...future,marks[marks.length-1]]);set(marks.slice(0,-1))}}>실행 취소</button>
 <button disabled={!future.length} onClick={()=>{set([...marks,future[future.length-1]]);redo(future.slice(0,-1))}}>다시 실행</button>
 <button disabled={!base.current} onClick={async()=>{try{await save(await jpeg(ref.current!),"jpg");status("편집 사본을 내보냈습니다.")}catch{status("저장 실패")}}}>JPG 저장</button>
 <button disabled={!base.current} className="primary" onClick={async()=>{try{commit(await jpeg(ref.current!));status("이 작업실의 보고서에 적용했습니다.")}catch{status("적용 실패")}}}>보고서에 적용</button>
 </div><p role="status">{msg}</p></section>
}
