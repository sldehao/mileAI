const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');const vm=require('node:vm');const path=require('node:path');
const html=fs.readFileSync(path.join(__dirname,'../../src/main/resources/static/chat.html'),'utf8');
const ok=data=>({ok:true,status:200,json:async()=>data});
async function page(initial=null){
 const elements=new Map();
 const element=()=>({value:'',textContent:'',children:[],disabled:false,hidden:false,classList:{add(){}},append(x){this.children.push(x)},replaceChildren(){this.children=[]},remove(){}});
 for(const m of html.matchAll(/id="([^"]+)"/g))elements.set(m[1],element());
 const requests=[];let response={ok:false,status:401,json:async()=>({})};
 class Socket{static OPEN=1;constructor(){this.readyState=0;this.sent=[];Socket.current=this}send(x){this.sent.push(JSON.parse(x))}close(){this.readyState=3;this.onclose?.()}open(){this.readyState=1;this.onopen()}}
 const context={document:{getElementById:id=>elements.get(id),createElement:element},location:{protocol:'http:',host:'localhost:8085'},WebSocket:Socket,AbortController,setInterval:()=>1,clearInterval(){},window:{addEventListener(){}},fetch:async(url,args)=>{requests.push({url,args});return url==='/api/auth/me'&&initial?ok(initial):response;}};
 vm.runInNewContext(html.split('<script>')[1].split('</script>')[0],context);
 await new Promise(resolve=>setImmediate(resolve));
 return {elements,requests,Socket,response(value){response=value}};
}
const user={authenticated:true,username:'alice',role:'CUSTOMER',csrfToken:'test-csrf'};
test('guest continues using streaming chat and conversation id',async()=>{
 const p=await page();p.Socket.current.open();p.elements.get('question').value='你好';p.elements.get('send').onclick();
 assert.equal(p.Socket.current.sent[0].message,'你好');
 p.Socket.current.onmessage({data:JSON.stringify({type:'start',requestId:p.Socket.current.sent[0].requestId,conversationId:'existing'})});
 p.Socket.current.onmessage({data:JSON.stringify({type:'done',requestId:p.Socket.current.sent[0].requestId})});
 p.elements.get('question').value='继续';p.elements.get('send').onclick();assert.equal(p.Socket.current.sent[1].conversationId,'existing');
});
test('account login replaces manual token entry, uses CSRF and clears password',async()=>{
 const p=await page();p.response(ok(user));p.elements.get('username').value='alice';p.elements.get('password').value='secret-password';await p.elements.get('login').onclick();
 assert.equal(p.elements.get('password').value,'');assert.equal(p.elements.get('supportPanel').hidden,true);
 p.response(ok({reply:'<script>untrusted</script>',calls:[{tool:'query_order',result:'{"code":"OK"}'}]}));
 p.elements.get('question').value='查订单';await p.elements.get('send').onclick();
 const req=p.requests.at(-1);assert.equal(req.url,'/api/business/agent/chat');assert.equal(req.args.headers['X-CSRF-Token'],'test-csrf');assert.equal(req.args.headers.Authorization,undefined);
 const bubbles=p.elements.get('messages').children;assert.equal(bubbles[1].children[1].textContent,'<script>untrusted</script>');
 p.response(ok({success:true}));await p.elements.get('logout').onclick();assert.equal(p.elements.get('messages').children.length,0);assert.equal(p.elements.get('accountActions').hidden,true);
});
test('refresh restores account session and support-specific workspace',async()=>{
 const p=await page({...user,username:'agent',role:'SUPPORT'});
 assert.equal(p.elements.get('supportPanel').hidden,false);assert.equal(p.Socket.current,undefined);
 assert.match(p.elements.get('identityNotice').textContent,/人工客服/);
});
test('registration shows recovery code once and clearing removes it',async()=>{
 const p=await page();p.response(ok({username:'alice',recoveryCode:'one-time-secret'}));
 p.elements.get('username').value='alice';p.elements.get('password').value='test-password-123';await p.elements.get('register').onclick();
 assert.equal(p.elements.get('recoveryValue').textContent,'one-time-secret');assert.equal(p.elements.get('password').value,'');
 p.elements.get('savedRecovery').onclick();assert.equal(p.elements.get('recoveryValue').textContent,'');assert.equal(p.elements.get('recoveryPanel').hidden,true);
});
test('invalid password does not activate business chat',async()=>{
 const p=await page();p.Socket.current.open();p.elements.get('username').value='alice';p.elements.get('password').value='wrong';await p.elements.get('login').onclick();
 assert.equal(p.elements.get('accountActions').hidden,true);p.elements.get('question').value='你好';p.elements.get('send').onclick();assert.equal(p.Socket.current.sent[0].message,'你好');
});
test('legacy demo redirects to sole customer page',()=>{
 const legacy=fs.readFileSync(path.join(__dirname,'../../src/main/resources/static/business-demo.html'),'utf8');assert.match(legacy,/location.replace\('\/chat.html'\)/);
});
