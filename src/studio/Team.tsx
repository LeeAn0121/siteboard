import {useEffect,useRef,useState} from "react"
import {bitmap,jpeg,type Item,type Session} from "./media"

type Packet={site:string;description:string;memo:string;location:string;photo:Blob}
export function Team({items,load,receive}:{items:Item[];load:(i:Item)=>Promise<Blob>;receive:Session["importFiles"]}){
 const conn=useRef<RTCPeerConnection|null>(null),channel=useRef<RTCDataChannel|null>(null)
 const [key,setKey]=useState(""),[input,setInput]=useState(""),[message,say]=useState(""),[connected,setConnected]=useState(false)
 const [inbox,add]=useState<Packet>(),[sending,busy]=useState(false)
 useEffect(()=>()=>conn.current?.close(),[])
 function wire(dc:RTCDataChannel){
  channel.current=dc;dc.binaryType="arraybuffer"
  let meta:Omit<Packet,"photo">|undefined,parts:ArrayBuffer[]=[],bytes=0
  dc.onopen=()=>{setConnected(true);say("연결되었습니다. 보낼 기록을 확인하세요.");setKey("");setInput("")}
  dc.onclose=()=>{setConnected(false);say("연결이 종료되었습니다.")}
  dc.onmessage=event=>{
   try{
    if(typeof event.data==="string"){
     if(event.data==="end"){
      if(!meta||!bytes)throw Error()
      add({...meta,photo:new Blob(parts,{type:"image/jpeg"})});meta=undefined;parts=[];bytes=0
     }else{
      if(event.data.length>16000)throw Error()
      const m=JSON.parse(event.data)
      if(![m.site,m.description,m.location,m.memo].every(v=>typeof v==="string")||!m.site.trim()||m.site.length>200)throw Error()
      meta={site:m.site,description:m.description,location:m.location,memo:m.memo};parts=[];bytes=0
     }
    }else if(meta && (bytes+=event.data.byteLength)<=8*1024*1024)parts.push(event.data)
    else throw Error()
   }catch{dc.close()}
  }
 }
 async function start(invite:boolean){
  try{
   if(!invite&&conn.current?.localDescription?.type==="offer"&&!conn.current.remoteDescription){
    const answer=JSON.parse(input)
    if(answer.type!=="answer")throw Error()
    await conn.current.setRemoteDescription(answer);say("연결 대기 중");return
   }
   conn.current?.close()
   const pc=conn.current=new RTCPeerConnection({iceServers:[]})
   pc.onicecandidate=e=>{if(!e.candidate)setKey(JSON.stringify(pc.localDescription))}
   pc.onconnectionstatechange=()=>{if(pc.connectionState==="failed")say("직접 연결할 수 없습니다. 같은 네트워크에서 다시 시도하세요.")}
   if(invite){wire(pc.createDataChannel("siteboard"));await pc.setLocalDescription(await pc.createOffer())}
   else{
    const offer=JSON.parse(input);if(offer.type!=="offer")throw Error()
    pc.ondatachannel=e=>wire(e.channel)
    await pc.setRemoteDescription(offer);await pc.setLocalDescription(await pc.createAnswer())
   }
   say(invite?"초대 코드를 전달한 뒤 상대방의 응답을 아래에 입력하세요.":"응답 코드를 초대한 사람에게 전달하세요.")
   setInput("")
  }catch{say("연결 코드와 브라우저 지원 여부를 확인하세요.")}
 }
 async function send(){
  const dc=channel.current,p=items[0]
  if(!dc||!p||sending)return
  busy(true)
  try{
   const data=await (await jpeg(await bitmap(await load(p),2000))).arrayBuffer()
   if(data.byteLength>8388608)throw Error()
   dc.send(JSON.stringify({site:p.site,description:p.description||p.caption,location:p.location||"",memo:p.memo||""}))
   for(let i=0;i<data.byteLength;i+=16384){
    while(dc.bufferedAmount>524288 && dc.readyState==="open")await new Promise(r=>setTimeout(r,30))
    dc.send(data.slice(i,i+16384))
   }
   dc.send("end");say("기록을 전송했습니다.")
  }catch{say("사진 크기 또는 연결 상태를 확인하세요.")}finally{busy(false)}
 }
 return <section><h3>기기 간 기록 공유</h3>
 <p>같은 네트워크의 두 브라우저에서 이 화면을 열어 주세요. 초대와 응답 코드는 신뢰하는 상대에게만 전달하세요. 이 화면을 닫으면 연결이 끝납니다.</p>
 {!connected?<><button onClick={()=>start(true)}>초대 코드 만들기</button>
 {key&&<><textarea readOnly aria-label="내 연결 코드" value={key} onFocus={e=>e.target.select()}/><button onClick={()=>navigator.clipboard.writeText(key).then(()=>say("코드를 복사했습니다.")).catch(()=>say("코드를 선택해 복사하세요."))}>코드 복사</button></>}
 <textarea placeholder="받은 초대 또는 응답 코드" value={input} onChange={e=>setInput(e.target.value)}/>
 <button disabled={!input.trim()} onClick={()=>start(false)}>받은 코드 적용</button></>:<>
 <p>한 번에 사진 1장과 현장명, 작업 내용, 위치, 메모를 전송합니다. 수신자는 새 기록으로 저장할 수 있습니다.</p>
 <button className="primary" disabled={items.length!==1||sending} onClick={send}>선택한 기록 1건 보내기</button>
 <button onClick={()=>conn.current?.close()}>연결 종료</button></>}
 <p role="status">{message}</p>
 {inbox&&<div><h3>받은 기록 · {inbox.site}</h3><p>{inbox.description} · {inbox.location} · {inbox.memo}</p>
 <button onClick={()=>add(undefined)}>거절</button>
 {receive?<button onClick={async()=>{
 try{
 const {photo,...info}=inbox
 const file=new File([await jpeg(await bitmap(photo,2000))],"team.jpg",{type:"image/jpeg"})
 await receive([file],info);add(undefined);say("내 기기에 저장했습니다.")
 }catch{say("사진을 확인하거나 저장할 수 없습니다.")}
 }}>내 기기에 저장</button>:<p>저장하려면 내 기기 모드로 연결하세요.</p>}</div>}
 </section>
}
