import { createHash } from "node:crypto";
import { deflateSync } from "node:zlib";
import { writeFileSync } from "node:fs";
import { join } from "node:path";
import { verificationContract } from "../emulator/native-session.ts";
const hash=(b:Buffer|string)=>createHash("sha256").update(b).digest("hex");
export function raster(black=false,height=720):Buffer {
 const chunk=(type:string,data:Buffer)=>{
  const t=Buffer.from(type),a=Buffer.concat([t,data]);let n=0xffffffff;
  for(const b of a){n^=b;for(let i=0;i<8;i++)n=n&1?(n>>>1)^0xedb88320:n>>>1;}
  const out=Buffer.alloc(data.length+12);out.writeUInt32BE(data.length);a.copy(out,4);out.writeUInt32BE((n^0xffffffff)>>>0,out.length-4);return out;
 };
 const header=Buffer.alloc(13);header.writeUInt32BE(1920);header.writeUInt32BE(height,4);header[8]=8;header[9]=2;
 const row=Buffer.alloc(1920*3+1,black?0:55);row[0]=0;
 // IHDR declares `height`; the scanline count must match it or cropped frames are not decodable PNGs.
 return Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),chunk("IHDR",header),chunk("IDAT",deflateSync(Buffer.concat(Array.from({length:height},()=>row)))),chunk("IEND",Buffer.alloc(0))]);
}
export function captureFixture(dir: string, crop?: {x:number;y:number;width:number;height:number}) {
  const sessionId="a".repeat(32),foreign="f".repeat(32),boot="aaaaaaaa-1111-2222-3333-444444444444",image=raster(false,crop?.height);
  const frames=["primary","secondary"].map((screen,index)=>({screen,file:screen+".png",source:"android_sdk",derived:false,sdk_display_id:index,display_id:null,width:1920,height:720,source_width:1920,source_height:720,rect:{x:0,y:0,width:1920,height:720},sha256:hash(image),sequence:"0",source_timestamp_ns:"0",source_clock_domain:"sdk",host_interval:{clock_domain:"host.steady",clock_id:sessionId,start_ns:"1",end_ns:"2"},freshness:{source_clock_mapped:false,newer_guest_frame_proven:false}}));
  let result:any={schema:2,screens:["primary","secondary"],session_id:sessionId,android_pid:123,android_boot_id:boot,accepted:true,frames_consistent:true,capture_mode:"parallel_fenced",atomic:false,android_boot_identity_verified:true,android_frames_verified:true,skew_upper_bound_ms:1,frames,cluster_powered:false,qnx_frame_verified:false};
  const request:any={schema:2,request_id:"request",op:"session.screenshot",profile:"free-09",session:{id:sessionId}};
  const requestFile=join(dir,"request.json"),stdout=join(dir,"response.json"),manifest=join(dir,"manifest.json"),alias=join(dir,crop?"primary.png":"chosen.png");
  if(crop){
    frames.pop();Object.assign(frames[0],{height:crop.height,rect:crop,derived:true});
    result.screens=["primary"];Object.assign(request,{screens:["primary"],rect:crop,artifact_dir:dir});
  }
  const action:any={id:1,args:["test","--root",dir,"--request",join(dir,"private.json")],nativeRequest:requestFile,nativeOperation:"session.screenshot",exitCode:0,context:{bootId:boot,runtime:{sessionId}},nativeAuthority:{requestId:"request",operationId:"c".repeat(32),sessionId,manifest,output:alias,display:"primary"},artifacts:[]};
  const retain=(path:string,bytes:Buffer,kind:string)=>{writeFileSync(path,bytes);const old=action.artifacts.find((a:any)=>a.path===path);if(old)old.sha256=hash(bytes);else action.artifacts.push({path,sha256:hash(bytes),kind});};
  const refresh=()=>{
   retain(requestFile,Buffer.from(JSON.stringify(request)),"request");
   retain(stdout,Buffer.from(JSON.stringify({schema:2,request_id:"request",operation_id:"c".repeat(32),ok:true,elapsed_ms:1,result})),"stdout");
   retain(manifest,Buffer.from(JSON.stringify(result)),"archive");
   for(const frame of frames)retain(join(dir,frame.file),image,"png");
   retain(alias,image,"png");
  };
  refresh();const evidence:any={schemaVersion:4,verificationContract,runtime:{sessionId,pid:123}};
  return { evidence, action, sessionId, boot, foreign, image, frames, request, result, retain, refresh, manifest, alias };
}

import {fixture,uiWire,fence} from "../emulator/native-tree-fixture.ts";
export function retainTree(dir:string,id:number,configure:(screen:any)=>void) {
  const tree=fixture();configure(tree.screens[0]);
  tree.observation_id=String(id).padStart(8,"0")+"-1111-2222-3333-444444444444";
  tree.completed_uptime_ms=String(100*id+20);
  const request={schema:2,request_id:`tree-${id}`,op:"session.ui",profile:fence.profile,session:{id:fence.sessionId},screen:"primary",timeout_ms:5000};
  const response={schema:2,request_id:request.request_id,operation_id:"c".repeat(32),ok:true,elapsed_ms:1,result:uiWire(tree)};
  const runtime={sessionId:fence.sessionId,pid:fence.pid,serial:"emulator-5554"};
  const evidence={schemaVersion:4,verificationContract,runtime,voyemuProfile:fence.profile,identity:{package:"kit"}};
  const nativeRequest=join(dir,`request-${id}.json`);
  const action={id,nativeRequest,nativeOperation:"session.ui",exitCode:0,args:["test","--root",dir,"--request",nativeRequest],
    context:{runtime,serial:runtime.serial,kit:"kit",bootId:fence.bootId},artifacts:[] as any[]};
  for(const [kind,path,value] of [["request",nativeRequest,request],["stdout",join(dir,`response-${id}.json`),response]] as const){
    const bytes=JSON.stringify(value);writeFileSync(path,bytes,{flag:"wx",mode:0o600});action.artifacts.push({kind,path,sha256:hash(bytes)});
  }
  return {evidence,action};
}

export function keyboardEvidence(dir:string,rect:{x:number;y:number;width:number;height:number}) {
  const capture=captureFixture(dir,rect);
  const tree=(id:number,start:string,end:string)=>{
    const retained=retainTree(dir,id,screen=>{
      const editor="com.pateonavi.naviapp",ime="com.qinggan.app.qgime";
      const window=screen.windows[0];window.package=editor;
      screen.windows.push({...window,id:8,package:ime,type:2,input_focused:false,active:false,bounds:rect});
      const field=screen.nodes[0];Object.assign(field,{package:editor,class:"android.widget.EditText",resource_id:"",focused:true});
      screen.nodes=[field,{...field,id:"2",window_id:8,package:ime,resource_id:ime+":id/alpha_view1",class:"android.view.View",focused:false,bounds:rect,clipped_bounds:rect}];
    });
    return {...retained,action:{...retained.action,caseNumber:9,startedMonotonicNs:start,finishedMonotonicNs:end}};
  };
  const before=tree(1,"1","10"), after=tree(3,"40","50");
  Object.assign(capture.action,{id:2,caseNumber:9,startedMonotonicNs:"20",finishedMonotonicNs:"30",context:structuredClone(before.action.context),keyboardDiagnostic:{before:1,after:3}});
  return {...before.evidence,preparedCheckInventory:[],imageCapture:"deferred",regressionScenario:"input",passed:false,boots:[],
    cases:Array.from({length:27},(_,i)=>({number:i+1,status:"not-run",actions:[],subchecks:[]})),actions:[before.action,capture.action,after.action]};
}
