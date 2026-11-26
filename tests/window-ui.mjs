import {chromium} from 'playwright';
import assert from 'node:assert/strict';
const b=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||'/usr/local/bin/chromium',args:['--no-sandbox']});
const contexts=[];
try {
 for (const width of [320,390,1280]) {
  const c=await b.newContext({viewport:{width,height:850}});contexts.push(c);const p=await c.newPage();await p.goto('http://localhost:5173/');
  await p.getByRole('button',{name:'Minimize transfer window'}).click();assert.equal(await p.locator('#window-body').isVisible(),false);
  await p.getByRole('button',{name:'Restore transfer window',exact:true}).click();assert.equal(await p.locator('#window-body').isVisible(),true);
  await p.getByRole('button',{name:'Expand transfer window'}).click();assert.equal(await p.locator('#window-zoom').getAttribute('aria-pressed'),'true');
  await p.getByRole('button',{name:'Restore transfer window size'}).click();
  await p.getByRole('button',{name:'Close transfer window'}).click();assert.equal(await p.locator('#transfer-window').isVisible(),false);assert.equal(await p.evaluate(()=>document.activeElement?.id),'window-reopen');
  await p.getByRole('button',{name:'Open transfer window'}).click();assert.equal(await p.locator('#window-body').isVisible(),true);
  assert.equal(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
  for (const button of await p.locator('.window-control').all()) {const r=await button.boundingBox();assert.ok(r.width>=44&&r.height>=44,`target size ${r.width}x${r.height}`);}
  await c.close();
 }
 const a=await b.newContext(),c=await b.newContext();contexts.push(a,c);await c.addInitScript(()=>Object.defineProperty(window,'showDirectoryPicker',{value:undefined,configurable:true}));const sender=await a.newPage(),receiver=await c.newPage();
 await Promise.all([sender.goto('http://localhost:5173/'),receiver.goto('http://localhost:5173/')]);await sender.locator('.device').first().waitFor();
 await receiver.getByRole('button',{name:'Close transfer window'}).click();await sender.locator('.device').first().click();await sender.locator('#files').setInputFiles({name:'sample.txt',mimeType:'text/plain',buffer:Buffer.from('test')});await sender.getByRole('button',{name:'Send files'}).click();
 await receiver.getByRole('heading',{name:'Incoming files'}).waitFor();assert.equal(await receiver.locator('#transfer-window').isVisible(),true);assert.equal(await receiver.locator('#window-body').isVisible(),true);await receiver.getByRole('button',{name:'Decline'}).click();
 console.log('PASS: window controls, focus, touch targets, narrow layouts, and incoming-request restoration');
} finally {await Promise.all(contexts.map(c=>c.close().catch(()=>{})));await b.close();}
