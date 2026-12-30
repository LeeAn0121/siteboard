import React,{useEffect,useRef,useState} from "react"
import {canvas,jpeg,photo,save,type Item,type Session} from "./media"

export function Camera({item,receive}:{item:Item;receive?:Session["importFiles"]}){
 const [active,setActive]=useState(false),[ready,setReady]=useState(false)
 const [alpha,fade]=useState(.4),[url,setUrl]=useState(""),[message,say]=useState("")
 const video=useRef<HTMLVideoElement>(null)
 useEffect(()=>{
  if(!active)return
  let stopped=false,stream:MediaStream|undefined,src=""
  async function start(){
   try{
    const blob=await photo(item)
    if(stopped)return
    src=URL.createObjectURL(blob);setUrl(src)
    stream=await navigator.mediaDevices.getUserMedia({audio:false,video:{facingMode:{ideal:"environment"},width:{ideal:1920}}})
    if(stopped){stream.getTracks().forEach(t=>t.stop());return}
    video.current!.srcObject=stream
    await video.current!.play()
    if(!stopped)setReady(true)
   }catch{
    if(!stopped){setActive(false);say("사진과 카메라 접근 권한을 확인하세요.")}
   }
  }
  void start()
  function hide(){if(document.hidden)setActive(false)}
  document.addEventListener("visibilitychange",hide)
  return()=>{stopped=true;document.removeEventListener("visibilitychange",hide);stream?.getTracks().forEach(t=>t.stop());URL.revokeObjectURL(src);setUrl("");setReady(false)}
 },[active,item.id])
 async function capture(){
  const v=video.current
  if(!v||!ready)return
  setReady(false)
  try{
   const c=canvas(v.videoWidth,v.videoHeight)
   c.getContext("2d")!.drawImage(v,0,0)
   const file=new File([await jpeg(c)],"현장비교.jpg",{type:"image/jpeg"})
   if(receive)await receive([file],{site:item.site,description:item.description||item.caption,location:item.location||"",group:item.group})
   else await save(file,"jpg","현장비교")
   setActive(false);say(receive?"새 기록으로 저장했습니다. 작업실을 다시 열면 목록에 표시됩니다.":"사진을 다운로드했습니다.")
  }catch{setReady(true);say("저장에 실패했습니다. 카메라와 저장 공간을 확인하세요.")}
 }
 return <section>
 {!active?<button onClick={()=>{say("");setActive(true)}}>같은 구도로 촬영</button>:<>
 <p>{item.site} · {item.caption} · 기존 사진은 가이드로만 표시됩니다.</p>
 <div style={{position:"relative"}}><video ref={video} playsInline muted style={{display:"block",width:"100%"}}/>
 {url&&<img alt="" src={url} style={{position:"absolute",inset:0,width:"100%",height:"100%",objectFit:"contain",opacity:alpha}}/>}</div>
 <label>기준 사진 농도<input type="range" min={0} max={1} step={.05} value={alpha} onChange={e=>fade(+e.target.value)}/></label>
 <button disabled={!ready} onClick={capture}>{receive?"촬영 후 새 기록으로 저장":"촬영 후 JPG 저장"}</button>
 <button onClick={()=>setActive(false)}>카메라 닫기</button></>}
 <p role="status">{message}</p></section>
}
