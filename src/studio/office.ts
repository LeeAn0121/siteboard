import {PDFDocument} from "pdf-lib"
import {Workbook} from "exceljs"
import {Document,Packer,Paragraph,ImageRun,PageOrientation} from "docx"
import {details,jpeg,layout,renderPage,save,type Item,type Options} from "./media"
export async function output(ext:string,items:Item[],o:Options,load:(p:Item)=>Promise<Blob>,progress:(t:string)=>void){
 const pages=layout(items,o.count,o.overrides)
 const book=new Workbook(),pdf=await PDFDocument.create()
 const sections:ConstructorParameters<typeof Document>[0]["sections"][number][]=[]
 for(const [i,list] of pages.entries()){
  progress("문서 작성 중 "+(i+1)+" / "+pages.length)
  const page=await renderPage(list,i,pages.length,o,load)
  const bytes=new Uint8Array(await (await jpeg(page)).arrayBuffer())
  const w=o.wide?841.89:595.28,h=o.wide?595.28:841.89
  if(ext==="pdf"){
    const image=await pdf.embedJpg(bytes)
    pdf.addPage([w,h]).drawImage(image,{x:0,y:0,width:w,height:h})
  }else if(ext==="docx"){
    sections.push({properties:{page:{size:{orientation:o.wide?PageOrientation.LANDSCAPE:PageOrientation.PORTRAIT,width:11906,height:16838},margin:{top:180,right:180,bottom:180,left:180}}},
     children:[new Paragraph({spacing:{after:0,before:0},children:[new ImageRun({type:"jpg",data:bytes,transformation:{width:Math.floor((w-36)*4/3),height:Math.floor((h-44)*4/3)}})]})]})
  }else{
    const sheet=book.addWorksheet("사진대지 "+(i+1),{pageSetup:{orientation:o.wide?"landscape":"portrait",paperSize:9,fitToPage:true,fitToWidth:1,fitToHeight:1}})
    sheet.getColumn(1).width=54;sheet.getColumn(2).width=62
    sheet.addRow([o.title,o.company]).font={bold:true,size:17}
    if(o.approval)sheet.addRow(["작성                         검토                         승인"])
    if(o.logo){const id=book.addImage({base64:o.logo,extension:"jpeg"});const r=sheet.addRow([]);r.height=54;sheet.addImage(id,{tl:{col:0,row:r.number-1},ext:{width:108,height:66}})}
    for(const p of list){
      const row=sheet.addRow(["",details(p,o)]);row.height=194;row.alignment={vertical:"middle",wrapText:true}
      const image=await createImageBitmap(await load(p))
      const c=document.createElement("canvas");c.width=720;c.height=490
      const s=Math.min(c.width/image.width,c.height/image.height),g=c.getContext("2d")!
      g.fillStyle="#fff";g.fillRect(0,0,c.width,c.height)
      g.drawImage(image,(720-image.width*s)/2,(490-image.height*s)/2,image.width*s,image.height*s);image.close()
      const id=book.addImage({base64:c.toDataURL("image/jpeg",.9),extension:"jpeg"})
      sheet.addImage(id,{tl:{col:0,row:row.number-1},ext:{width:360,height:245}})
    }
    sheet.headerFooter.oddFooter="&C&P / &N"
  }
 }
 const blob=ext==="pdf"?new Blob([new Uint8Array(await pdf.save())],{type:"application/pdf"}):ext==="docx"?await Packer.toBlob(new Document({sections})):new Blob([await book.xlsx.writeBuffer()],{type:"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"})
 await save(blob,ext,o.title)
}
declare global {interface Window {siteboardOutput?:typeof output}}
window.siteboardOutput=output
