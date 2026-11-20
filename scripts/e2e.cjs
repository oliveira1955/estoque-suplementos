/* Run against an isolated dev instance. Creates fictitious fixtures; never run on production. */
const assert=require('node:assert/strict');
const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright-core');
(async()=>{
 const base=process.env.E2E_URL||'http://localhost:8080';
 const browser=await chromium.launch({executablePath:process.env.CHROME_PATH||'/opt/google/chrome/chrome',headless:true,args:['--no-sandbox']});
 try{
 const context=await browser.newContext({viewport:{width:1440,height:1000}}),page=await context.newPage();
 const errors=[];page.on('pageerror',e=>errors.push(e.message));page.on('response',r=>{if(r.status()>=500)errors.push(`${r.status()} ${r.url()}`);});
 await page.goto(base);await page.locator('[name=username]').fill('admin');await page.locator('[name=password]').fill('admin-local-123');await page.getByRole('button',{name:'Entrar na minha loja'}).click();await page.getByRole('heading',{name:'Tudo sob controle.'}).waitFor();
 const me=await page.evaluate(()=>api('/me'));assert.equal(me.development,true,'E2E only supports isolated development profile');
 const fixture=await page.evaluate(async()=>{
  const suffix=Date.now().toString();
  const create=async(name,price,cost,qty)=>{const p=await api('/products',{method:'POST',body:{sku:name+suffix,name:name+' '+suffix,brand:'E2E',variant:'Chocolate 900g',price,minStock:3}});if(qty)await api('/receipts',{method:'POST',body:{productId:p.id,code:'L'+suffix,expiresOn:new Date(Date.now()+365*86400000).toISOString().slice(0,10),unitCost:cost,quantity:qty}});return p.id;};
  const whey=await create('Whey',100,40,20),creatine=await create('Creatina',50,15,20),gift=await create('Brinde',10,1,10),kit=await create('Kit',140,0,0);
  const detail={category:'Proteínas',flavor:'Chocolate',weightLabel:'900g',presentation:'Pó',barcode:'E2E-'+suffix,leadDays:7,kind:'SINGLE',active:true,components:[]};await api(`/products/${whey}/details`,{method:'PUT',body:detail});
  const digits=Array.from({length:9},()=>Math.floor(Math.random()*10));for(let n=9;n<=10;n++){const sum=digits.reduce((s,v,i)=>s+v*(n+1-i),0);const check=11-sum%11;digits.push(check>9?0:check);}const c=await api('/customers',{method:'POST',body:{name:'Cliente E2E '+suffix,cpf:digits.join('')}});
  const initial=await api('/sales',{method:'POST',body:{requestKey:crypto.randomUUID(),customerId:c.id,paymentMethod:'PIX',items:[{productId:whey,quantity:5}]}});
  return {whey,creatine,gift,kit,customer:c.id,initialSale:initial.id,barcode:detail.barcode,suffix};
 });
 // Configure a kit through the actual variation form.
 await page.getByRole('button',{name:'Produtos e estoque',exact:false}).click();await page.getByRole('row').filter({hasText:'Kit '+fixture.suffix}).getByRole('button',{name:'Detalhes / kit'}).click();
 await page.locator('[name=kind]').selectOption('KIT');await page.locator(`[name="component_${fixture.whey}"]`).fill('1');await page.locator(`[name="component_${fixture.creatine}"]`).fill('1');await page.getByRole('button',{name:'Salvar',exact:true}).click();await page.locator('dialog').waitFor({state:'hidden'});
 assert.equal((await page.evaluate(()=>api('/products'))).find(p=>p.id===fixture.kit).stock,15);
 // Create a redemption in the management screen.
 await page.getByRole('button',{name:'Programa de fidelidade',exact:false}).click();await page.getByRole('button',{name:'Recompensa',exact:false}).click();await page.locator('[name=name]').fill('Desconto E2E '+fixture.suffix);await page.getByRole('button',{name:'Salvar',exact:true}).click();await page.locator('dialog').waitFor({state:'hidden'});
 await page.getByRole('button',{name:'Nova venda',exact:false}).first().click();const scanner=page.locator('#pos-search');await scanner.fill(fixture.barcode);await scanner.press('Enter');await page.locator('#sale-customer').selectOption(fixture.customer);const reward=await page.locator('#sale-reward option').filter({hasText:'Desconto E2E '+fixture.suffix}).getAttribute('value');await page.locator('#sale-reward').selectOption(reward);await page.getByRole('button',{name:'Confirmar venda',exact:false}).click();await page.getByText(/Venda #.*confirmada/).waitFor();
 let account=await page.evaluate(id=>api(`/customers/${id}/account`),fixture.customer);assert.equal(account.customer.points,85);
 // Personal card and anonymous consultation.
 await page.getByRole('button',{name:'Clientes e fidelidade',exact:false}).click();await page.locator(`[data-market=card][data-id="${fixture.customer}"]`).click();await page.locator('dialog img').waitFor();await page.waitForFunction(()=>document.querySelector('dialog img')?.naturalWidth>0);const link=await page.locator('dialog a').getAttribute('href');const cardContext=await browser.newContext();const card=await cardContext.newPage();await card.goto(link);await card.getByRole('heading',{name:/Olá,/}).waitFor();assert.match(await card.locator('.member-card').innerText(),/85/);assert(!(await card.content()).includes('52998224725'));await card.setViewportSize({width:390,height:844});assert.equal(await card.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);await cardContext.close();await page.getByRole('button',{name:'Fechar',exact:true}).click();
 // Partial/full return form linked to the original discounted sale.
 await page.locator('nav [data-page=sales]').click();await page.getByRole('button',{name:'Detalhes',exact:true}).first().click();await page.locator('input[name^=return_]').fill('1');let returnLost=false;await page.route('**/api/sales/*/returns',async route=>{if(!returnLost){returnLost=true;await route.fetch();await route.abort('failed');}else await route.continue();});await page.getByRole('button',{name:'Salvar',exact:true}).click();await page.locator('#modal-error').filter({hasText:/./}).waitFor();await page.getByRole('button',{name:'Salvar',exact:true}).click();await page.locator('dialog').waitFor({state:'hidden'});await page.unroute('**/api/sales/*/returns');account=await page.evaluate(id=>api(`/customers/${id}/account`),fixture.customer);assert.equal(account.customer.points,500);
 const originalSale=page.locator(`[data-market="sale"][data-id="${fixture.initialSale}"]`);
 await originalSale.click();
 await page.locator('input[name^=return_]').fill('1');
 await page.getByLabel('Operação').selectOption('exchanges');
 await page.getByLabel('Produto de reposição').selectOption(fixture.creatine);
 await page.getByRole('button',{name:'Adicionar produto'}).click();
 await page.getByLabel('Produto de reposição').last().selectOption(fixture.gift);
 let exchangeLost=false;
 await page.route('**/api/sales/*/exchanges',async route=>{
  if(!exchangeLost){exchangeLost=true;await route.fetch();await route.abort('failed');}else await route.continue();
 });
 await page.getByRole('button',{name:'Salvar',exact:true}).click();
 await page.locator('#modal-error').filter({hasText:/./}).waitFor();
 await page.getByRole('button',{name:'Salvar',exact:true}).click();
 await page.getByText(/Troca registrada. Diferença:/).waitFor();
 await page.unroute('**/api/sales/*/exchanges');
 await originalSale.click();
 await page.locator('dialog').getByText(/Venda original #.*Reposição #/).waitFor();
 const history=await page.evaluate(id=>api(`/sales/${id}`),fixture.initialSale);
 assert.equal(history.exchanges.length,1);
 assert.equal(history.exchanges[0].difference,-40);
 const replacement=await page.evaluate(id=>api(`/sales/${id}`),history.exchanges[0].replacement_sale_id);
 assert.equal(replacement.lines.length,2);
 assert.equal(replacement.exchanges[0].original_sale_id,fixture.initialSale);
 await page.getByRole('button',{name:'Fechar',exact:true}).click();
 // Open and close a real cash session with a cash sale.
 await page.getByRole('button',{name:'Caixa',exact:false}).click();await page.getByRole('button',{name:'Abrir meu caixa'}).click();await page.locator('[name=openingCash]').fill('50');await page.getByRole('button',{name:'Salvar',exact:true}).click();await page.locator('dialog').waitFor({state:'hidden'});await page.getByRole('button',{name:'Nova venda',exact:false}).first().click();await page.locator('#pos-search').fill(fixture.barcode);await page.locator('#pos-search').press('Enter');await page.locator('#sale-payment').selectOption('CASH');await page.getByRole('button',{name:'Confirmar venda',exact:false}).click();await page.getByText(/Venda #.*confirmada/).waitFor();await page.getByRole('button',{name:'Caixa',exact:false}).click();await page.getByRole('button',{name:'Fechar e conferir'}).click();await page.locator('[name=countedCash]').fill('150');await page.getByRole('button',{name:'Salvar',exact:true}).click();await page.locator('dialog').waitFor({state:'hidden'});
 // Simulate losing the response after the server committed the sale, then recover after reload.
 const before=(await page.evaluate(()=>api('/sales'))).length;
 await page.locator('nav [data-page=pos]').click();await page.locator('#pos-search').fill(fixture.barcode);await page.locator('#pos-search').press('Enter');
 let lost=false;await page.route('**/api/sales',async route=>{if(route.request().method()==='POST'&&!lost){lost=true;await route.fetch();await route.abort('failed');}else await route.continue();});
 await page.getByRole('button',{name:'Confirmar venda',exact:false}).click();await page.locator('#checkout-error').filter({hasText:'Tente novamente'}).waitFor();
 await page.reload();await page.getByRole('heading',{name:'Uma nova venda.'}).waitFor();assert.equal(await page.locator('#sale-payment').isDisabled(),true);
 await page.getByRole('button',{name:'Confirmar venda',exact:false}).click();await page.getByText(/Venda #.*confirmada/).waitFor();await page.unroute('**/api/sales');assert.equal((await page.evaluate(()=>api('/sales'))).length,before+1);
 await page.getByRole('button',{name:'Relatórios',exact:false}).click();
 await page.getByRole('heading',{name:'Produtos parados e risco de ruptura'}).waitFor();
 await page.getByText('Clientes que recompraram no período',{exact:true}).waitFor();
 for(const title of ['Reposição e validade','Campanhas e recompra','Auditoria']){await page.getByRole('button',{name:title,exact:false}).click();await page.locator('#page-content h1').waitFor();await page.waitForFunction(()=>!document.querySelector('#page-content').innerText.includes('undefined'));}
 await page.getByRole('button',{name:'Visão geral',exact:false}).click();await page.getByRole('heading',{name:'Tudo sob controle.'}).waitFor();await page.setViewportSize({width:390,height:844});assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);if(process.env.E2E_SCREENSHOT_DIR){const fs=require('node:fs');fs.mkdirSync(process.env.E2E_SCREENSHOT_DIR,{recursive:true});await page.screenshot({path:process.env.E2E_SCREENSHOT_DIR+'/mobile.png',fullPage:true});await page.setViewportSize({width:1440,height:1000});await page.screenshot({path:process.env.E2E_SCREENSHOT_DIR+'/desktop.png',fullPage:true});}assert.deepEqual(errors,[]);
 console.log('PASS: login, kit, scanner, reward, checkout, public QR card, return, atomic exchange, cash closing, insights, mobile and lost-response recovery.');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
