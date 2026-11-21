'use strict';
const $ = s => document.querySelector(s);
const esc = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const money = v => Number(v || 0).toLocaleString('pt-BR', {style:'currency',currency:'BRL'});
const number = v => Number(v || 0).toLocaleString('pt-BR');
const date = v => v ? new Date(String(v).length === 10 ? v+'T12:00:00' : v).toLocaleDateString('pt-BR') : '—';
const iso = d => `${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}`;
let pendingSale = null;
let marketRewards = [], selectedReward = '';
let selectedCustomer = '', selectedPayment = 'PIX', productQuery = '', posQuery = '';
let csrf, me, stream, stockInterval, page = 'dashboard', products = [], customers = [], cart = new Map(), requestKey = crypto.randomUUID();
let period = 'month', customFrom, customTo, dashboardData, renderVersion = 0, busy = false, refreshTimer;
const titles = {dashboard:'Visão geral',pos:'Nova venda',products:'Produtos e estoque',sales:'Vendas',customers:'Clientes e fidelidade',movements:'Movimentações',users:'Acessos',profile:'Meu perfil'};
async function token() { csrf = await (await fetch('/api/csrf')).json(); }
async function api(path, options = {}) {
 const headers = {...options.headers};
 if (options.body && typeof options.body !== 'string') {options.body=JSON.stringify(options.body);headers['Content-Type']='application/json';}
 if (options.method && options.method !== 'GET') { if(!csrf) await token(); headers[csrf.headerName]=csrf.token; }
 const response = await fetch('/api'+path,{...options,headers});
 if(!response.ok) {
  let data={};try{data=await response.json();}catch{}
  if(response.status===401 && path!=='/login') {showLogin();}
  const e=new Error(data.message || (response.status===403?'Você não tem permissão ou sua sessão expirou. Entre novamente.':'Não foi possível concluir a operação.'));
  e.status=response.status;throw e;
 }
 return response.status===204 || response.headers.get('content-length')==='0' ? null : response.text().then(t=>t?JSON.parse(t):null);
}
let toastTimer;
function toast(message) {$('#toast').textContent=message;$('#toast').hidden=false;clearTimeout(toastTimer);toastTimer=setTimeout(()=>$('#toast').hidden=true,6000);}
function showLogin() {if(stream)stream.close();clearInterval(stockInterval);$('#app').hidden=true;$('#login-screen').hidden=false;me=null;}
async function start() {
 await token();
 try{me=await api('/me');}catch{return;}
 $('#login-screen').hidden=true;$('#app').hidden=false;
 $('#username').textContent=me.profile.name;
 $('#avatar').innerHTML=avatarContent(me.profile);
 $('#role').textContent=roleLabel(me.profile.role);
 document.querySelectorAll('[data-admin]').forEach(e=>e.hidden=!me.admin);document.querySelectorAll('[data-owner]').forEach(e=>e.hidden=!me.owner);
 $('#dev-banner').hidden=!me.development;
 $('#today-label').textContent=new Date().toLocaleDateString('pt-BR',{weekday:'long',day:'numeric',month:'long'});
 page=me.admin?'dashboard':'pos';cart.clear();pendingSale=null;selectedReward='';selectedCustomer='';selectedPayment='PIX';
 try{const saved=JSON.parse(sessionStorage.getItem('pendingSale')||'null');if(saved?.username===me.username){pendingSale=saved.payload;cart=new Map(pendingSale.items.map(i=>[i.productId,i.quantity]));selectedCustomer=pendingSale.customerId||'';selectedReward=pendingSale.rewardId||'';selectedPayment=pendingSale.paymentMethod;requestKey=pendingSale.requestKey;page='pos';}}catch{}
 await navigate(page);connect();
}
$('#login-form').addEventListener('submit',async e=>{
 e.preventDefault();const button=e.submitter;button.disabled=true;$('#login-error').textContent='';
 try{await token();await api('/login',{method:'POST',body:new URLSearchParams(new FormData(e.target)).toString(),headers:{'Content-Type':'application/x-www-form-urlencoded'}});await start();e.target.reset();}
 catch(error){$('#login-error').textContent=error.message;}finally{button.disabled=false;}
});
async function logout(){try{await api('/logout',{method:'POST'});cart.clear();showLogin();await token();}catch(e){toast(e.message);}}
$('#logout').addEventListener('click',logout);$('#logout-mobile').addEventListener('click',logout);
function connect() {
 if(stream)stream.close();
 clearInterval(stockInterval);
 if(me.stock_polling){
  $('#connection').textContent='Estoque atualizado periodicamente';
  stockInterval=setInterval(scheduleRefresh,12000);
  return;
 }
 stream=new EventSource('/api/events');
 stream.addEventListener('ready',()=>{$('#connection').textContent='Estoque conectado';scheduleRefresh();});
 stream.addEventListener('stock',scheduleRefresh);
 stream.onerror=()=>{$('#connection').textContent='Reconectando estoque…';};
}
function scheduleRefresh(){clearTimeout(refreshTimer);refreshTimer=setTimeout(async()=>{
 if(!me || busy || $('#modal').open || page==='profile' || page==='users')return;
 if(document.activeElement?.matches('input,select')){scheduleRefresh();return;}
 try{await render();}catch(e){toast(e.message);}
},200);}
// Refresh on tab return too: a browser may suspend its event stream in the background.
document.addEventListener('visibilitychange',()=>{if(!document.hidden && me)scheduleRefresh();});
async function navigate(next) {page=next;document.querySelectorAll('nav button').forEach(b=>b.classList.toggle('active',b.dataset.page===page));$('#breadcrumb').textContent=titles[page];await render();}
document.querySelectorAll('nav button').forEach(button=>button.addEventListener('click',()=>navigate(button.dataset.page).catch(e=>toast(e.message))));
document.querySelectorAll('[data-profile-page]').forEach(button=>button.addEventListener('click',()=>navigate('profile').catch(e=>toast(e.message))));
function roleLabel(role){return {ADMIN:'Administrador',MANAGER:'Gerente',SELLER:'Vendedor'}[role] || role;}
function avatarContent(profile){
 if(profile.avatar)return `<img src="${esc(profile.avatar)}" alt="" width="80" height="80">`;
 return esc(profile.name.trim().split(/\s+/).slice(0,2).map(part=>part[0].toUpperCase()).join(''));
}
function profileIdentity(profile){
 return `<div class="staff-identity"><span class="staff-avatar" aria-hidden="true">${avatarContent(profile)}</span><div><strong>${esc(profile.name)}</strong><small>@${esc(profile.username)}</small></div></div>`;
}
function heading(title, subtitle, actions='') {return `<div class="page-heading"><div><p class="eyebrow">${page==='dashboard'?'SEU NEGÓCIO EM NÚMEROS':'GESTÃO DA LOJA'}</p><h1>${title}</h1><p>${subtitle}</p></div><div class="heading-actions">${actions}</div></div>`;}
function empty(text) {return `<div class="empty">${text}</div>`;}
function productName(p){return `<div class="product-cell"><span class="product-symbol">${esc(p.brand?.slice(0,1)||'S')}</span><div><strong>${esc(p.name)}</strong><small>${esc(p.brand)} · ${esc(p.variant)}</small></div></div>`;}
function stockBadge(p){return `<span class="badge ${Number(p.stock)===0?'bad':Number(p.stock)<=Number(p.min_stock)?'warn':''}">${number(p.stock)} un.</span>`;}
function table(headers,rows){return `<div class="table-wrap"><table><thead><tr>${headers.map(h=>`<th>${h}</th>`).join('')}</tr></thead><tbody>${rows.join('')}</tbody></table></div>`;}
function range(){let to=new Date(),from=new Date();from.setHours(0,0,0,0);if(period==='week')from.setDate(from.getDate()-((from.getDay()+6)%7));if(period==='month')from.setDate(1);if(period==='year'){from.setMonth(0,1);}if(period==='custom')return [customFrom||iso(from),customTo||iso(to)];return [iso(from),iso(to)];}
async function render(){
 const version=++renderVersion;const active=page;let html;
 if(page==='dashboard'){
  const [from,to]=range();dashboardData=await api(`/dashboard?from=${from}&to=${to}`);const d=dashboardData,s=d.summary;
  const selected=v=>period===v?'selected':'';
  const filters=`<select id="period" aria-label="Período"><option value="today" ${selected('today')}>Hoje</option><option value="week" ${selected('week')}>Esta semana</option><option value="month" ${selected('month')}>Este mês</option><option value="year" ${selected('year')}>Este ano</option><option value="custom" ${selected('custom')}>Personalizado</option></select><button class="primary" data-action="go-sale">＋ Nova venda</button>`;
  const metric=(label,value,note,icon,emphasis='')=>`<article class="card metric ${emphasis}"><div class="metric-label">${label}<span>${icon}</span></div><div class="metric-value">${value}</div><p class="metric-note">${note}</p></article>`;
  html=heading('Tudo sob controle.', 'Acompanhe os resultados e o que precisa da sua atenção.',filters);
  if(period==='custom')html+=`<form id="custom-range" class="period-custom"><label>De<input type="date" name="from" value="${from}" required></label><label>Até<input type="date" name="to" value="${to}" required></label><button class="secondary">Aplicar período</button></form>`;
  html+=`<section class="metrics" aria-label="Indicadores">${metric('Faturamento',money(s.revenue),`${number(s.sales_count)} vendas no período`,'↗','emphasis')}${metric('Margem bruta',money(s.gross_profit),`${number(s.margin)}% do faturamento`,'◫')}${metric('Custo dos itens vendidos',money(s.cost),'Custo registrado em cada venda','▦')}${metric('Ticket médio',money(s.average_ticket),'Valor médio por venda','↗')}</section>`;
  html+=`<div class="dashboard-grid"><section class="card"><div class="card-head"><div><h3>Ritmo de vendas</h3><p>Faturamento diário · ${date(from)} a ${date(to)}</p></div><span class="chip">Receita</span></div>${chart(d.daily)}<div class="chart-summary"><span>Vendas confirmadas, sem cancelamentos</span><strong>${money(s.revenue)}</strong></div></section><section class="card"><div class="card-head"><div><h3>Produtos mais vendidos</h3><p>Os favoritos dos seus clientes</p></div><span class="chip">Top 5</span></div>${d.top_products.length?table(['Produto','Unidades'],d.top_products.map((p,i)=>`<tr><td><strong>${i+1}. ${esc(p.name)}</strong><small>${esc(p.variant)}</small></td><td>${number(p.units)}</td></tr>`)):empty('As primeiras vendas vão aparecer aqui.')}</section></div>`;
  html+=`<div class="dashboard-grid alerts"><section class="card"><div class="card-head"><div><h3>Atenção ao estoque</h3><p>Produtos no limite mínimo e lotes próximos da validade</p></div><span class="badge warn">${d.low_stock.length+d.expiring_lots.length} alertas</span></div>${d.low_stock.map(p=>`<div class="alert-row"><span class="alert-icon">↓</span><div><strong>${esc(p.name)}</strong><small>${esc(p.variant)} · mínimo ${number(p.min_stock)} un.</small></div>${stockBadge(p)}</div>`).join('')}${d.expiring_lots.map(l=>`<div class="alert-row"><span class="alert-icon">◷</span><div><strong>${esc(l.name)}</strong><small>Lote ${esc(l.code)} · ${number(l.quantity)} un.</small></div><span class="badge warn">Validade ${date(l.expires_on)}</span></div>`).join('')}${!d.low_stock.length&&!d.expiring_lots.length?empty('Tudo certo por aqui. Nenhum alerta no momento.'):''}</section><section class="card"><div class="card-head"><div><h3>Capital em estoque</h3><p>Valor de compra das unidades disponíveis</p></div><span class="chip">Atual</span></div><div class="metric-value">${money(d.inventory_cost)}</div><p class="note">Exclui lotes vencidos. A margem bruta considera apenas o custo dos produtos vendidos; taxas, frete e despesas operacionais ainda não são descontados.</p><button class="secondary full" data-action="go-products">Gerenciar estoque <span>→</span></button></section></div>`;
 }else if(page==='products'){
  products=await api('/products');let lots=me.admin?await api('/lots'):[];
  html=heading('Produtos e estoque','Cada sabor e tamanho tem seu próprio SKU e saldo.',me.admin?'<button class="secondary" data-action="receipt">↓ Entrada de lote</button><button class="primary" data-action="product">＋ Novo produto</button>':'');
  html+=`<div class="toolbar"><input id="product-search" type="search" value="${esc(productQuery)}" placeholder="Buscar produto, marca ou SKU" aria-label="Buscar produto"></div><section class="card" id="product-table">${productTable(products.filter(p=>matches(p,productQuery)))}</section>`;
  if(me.admin)html+=`<section class="card alerts"><div class="card-head"><div><h3>Lotes e validades</h3><p>Saída automática pelo lote com vencimento mais próximo</p></div><button class="secondary" data-action="adjust">Ajustar estoque</button></div>${lots.length?table(['Produto / lote','Validade','Custo unitário','Saldo'],lots.map(l=>`<tr><td><strong>${esc(l.name)}</strong><small>${esc(l.variant)} · ${esc(l.code)}</small></td><td>${date(l.expires_on)}</td><td>${money(l.unit_cost)}</td><td>${number(l.quantity)} un.</td></tr>`)):empty('Registre uma entrada de lote para disponibilizar produtos para venda.')}</section>`;
 }else if(page==='pos'){
  [products,customers,marketRewards]=await Promise.all([api('/products'),api('/customers'),api('/rewards')]);products=products.filter(p=>p.active);
  html=heading('Uma nova venda.','Escolha os produtos e confirme. O estoque é conferido ao concluir.');
  html+=`<div class="pos-grid"><section><div class="toolbar"><input id="pos-search" type="search" value="${esc(posQuery)}" placeholder="Buscar ou ler código de barras + Enter" aria-label="Buscar produto"></div><div id="pos-products" class="product-grid">${posProducts(products.filter(p=>matches(p,posQuery)))}</div></section><section id="cart" class="card cart"></section></div>`;
 }else if(page==='sales'){
  const sales=await api('/sales');
  html=heading('Histórico de vendas',me.admin?'Últimas 100 vendas da loja.':'Suas últimas 100 vendas.','<button class="primary" data-action="go-sale">＋ Nova venda</button>');
  html+=`<section class="card">${sales.length?table(['Venda / data','Cliente','Vendedor','Pagamento','Valor','Status',...(me.admin?['']:[])],sales.map(s=>`<tr><td><strong>#${esc(s.id.slice(0,8))}</strong><small>${date(s.created_at)}</small></td><td>${esc(s.customer_name||'Sem identificação')}</td><td>${esc(s.seller)}</td><td>${({PIX:'Pix',CASH:'Dinheiro',CREDIT:'Crédito',DEBIT:'Débito'})[s.payment_method]}</td><td>${money(Number(s.total)-Number(s.refunded_total||0))}<small>Devolvido ${money(s.refunded_total)}</small></td><td><span class="badge ${s.cancelled_at?'bad':''}">${s.cancelled_at?'Cancelada':'Confirmada'}</span><button class="secondary" data-market="sale" data-id="${s.id}">Detalhes</button></td>${me.admin?`<td>${s.cancelled_at?'':`<button class="danger" data-cancel="${s.id}">Cancelar</button>`}</td>`:''}</tr>`)):empty('Nenhuma venda registrada ainda.')}</section>`;
 }else if(page==='customers'){
  customers=await api('/customers');me.points_per_real=(await api('/settings')).points_rate;
  html=heading('Relacionamentos que ficam.','Clientes e fidelidade por valor gasto.','<button class="primary" data-action="customer">＋ Novo cliente</button>');
  html+=`<div class="info-box"><strong>R$ 1 em compras = ${number(me.points_per_real)} ponto(s)</strong><br>Os pontos entram após a confirmação da venda e são estornados no cancelamento. Consulte o extrato, as recompensas e o cartão QR de cada cliente. As regras por produto/categoria têm prioridade sobre a regra geral.</div><form id="customer-search" class="toolbar"><input name="cpf" placeholder="Buscar pelo CPF completo" aria-label="CPF completo"><button class="secondary">Buscar</button></form><section id="customers-table" class="card">${customerTable(customers)}</section>`;
 }else if(page==='movements'){
  const movements=await api('/movements');
  html=heading('Cada unidade tem uma história.','Últimas 200 movimentações de entrada, venda, ajuste e estorno.');
  html+=`<section class="card">${movements.length?table(['Produto / lote','Movimentação','Quantidade','Responsável','Data'],movements.map(m=>`<tr><td><strong>${esc(m.name)}</strong><small>${esc(m.code)}</small></td><td>${esc(m.reason)}</td><td><span class="badge ${m.quantity<0?'warn':''}">${m.quantity>0?'+':''}${number(m.quantity)}</span></td><td>${esc(m.actor)}</td><td>${date(m.created_at)}</td></tr>`)):empty('As movimentações aparecem aqui assim que você receber ou vender produtos.')}</section>`;
 }else if(page==='profile'){
  const profile=me.profile;
  html=heading('Meu perfil','Confira seus dados e o nível de acesso à loja.');
  html+=`<section class="card profile-card">${profileIdentity(profile)}
   <dl class="profile-details">
    <div><dt>Perfil de acesso</dt><dd>${esc(roleLabel(profile.role))}</dd></div>
    <div><dt>Área</dt><dd>${esc(profile.department||'Não informada')}</dd></div>
    <div><dt>E-mail</dt><dd>${esc(profile.email||'Não informado')}</dd></div>
   </dl></section>`;
 }else if(page==='users'){
  const staff=await api('/users');
  html=heading('Equipe e acessos','Consulte as contas da loja e cadastre acessos individuais.','<button class="primary" data-action="user">＋ Novo acesso</button>');
  html+=`<section class="card">${table(['Pessoa / usuário','Perfil','Área','E-mail','Situação'],staff.map(profile=>`<tr>
   <td>${profileIdentity(profile)}</td><td>${esc(roleLabel(profile.role))}</td><td>${esc(profile.department||'—')}</td>
   <td>${esc(profile.email||'—')}</td><td><span class="badge ${profile.enabled?'':'bad'}">${profile.enabled?'Ativo':'Inativo'}</span></td></tr>`))}</section>`;
  html+=`<section class="card"><h3>Administrador</h3><p class="note">Gerencia produtos, lotes, ajustes, cancelamentos e contas. Visualiza custos, margens e todas as vendas.</p><h3>Gerente</h3><p class="note">Gerencia operação, regras, relatórios, caixa e devoluções. A criação de acessos fica restrita ao administrador.</p><h3>Vendedor</h3><p class="note">Consulta disponibilidade, cadastra clientes, conclui vendas e acompanha as próprias vendas.</p></section>`;
 }else if(Object.hasOwn(marketTitles,page)){html=await renderMarket();}
 if(version!==renderVersion || active!==page || !me)return;
 $('#page-content').innerHTML=html;if(page==='pos')renderCart();bindPage();bindMarket();
}
function chart(daily){
 const width=650,height=210,left=45,right=12,top=12,bottom=30,max=Math.max(1,...daily.map(d=>Number(d.revenue)));
 const points=daily.map((d,i)=>[left+(width-left-right)*i/Math.max(1,daily.length-1),height-bottom-(height-top-bottom)*Number(d.revenue)/max]);
 const path=points.map((p,i)=>`${i?'L':'M'}${p[0].toFixed(1)},${p[1].toFixed(1)}`).join(' ');
 let grid='';for(let i=0;i<4;i++){let y=top+(height-top-bottom)*i/3;grid+=`<line class="chart-grid" x1="${left}" x2="${width-right}" y1="${y}" y2="${y}"/><text class="chart-label" x="0" y="${y+4}">${number(Math.round(max*(1-i/3)))}</text>`;}
 return `<svg class="chart" viewBox="0 0 ${width} ${height}" role="img" aria-label="Faturamento diário em reais. Total ${esc(money(daily.reduce((s,d)=>s+Number(d.revenue),0)))}">${grid}<path class="chart-area" d="${path} L${points.at(-1)[0]},${height-bottom} L${left},${height-bottom} Z"/><path class="chart-line" d="${path}"/>${points.map((p,i)=>`<circle cx="${p[0]}" cy="${p[1]}" r="2.5" fill="#17694f"><title>${date(daily[i].date)}: ${money(daily[i].revenue)}</title></circle>`).join('')}</svg><div class="chart-labels"><span>${date(daily[0].date)}</span><span>${date(daily.at(-1).date)}</span></div>`;
}
function productTable(items){return items.length?table(['Produto','SKU','Preço de venda','Disponível','Situação',...(me.admin?['']:[])],items.map(p=>`<tr><td>${productName(p)}</td><td>${esc(p.sku)}</td><td>${money(p.promo_price??p.price)}</td><td>${stockBadge(p)}</td><td><span class="badge ${Number(p.stock)<=Number(p.min_stock)?'warn':''}">${Number(p.stock)===0?'Sem estoque':Number(p.stock)<=Number(p.min_stock)?'Repor estoque':'Em dia'}</span>${p.expired_stock>0?`<small>${number(p.expired_stock)} un. vencidas bloqueadas</small>`:''}${p.active?'':'<small>Inativo</small>'}</td>${me.admin?`<td><button class="secondary" data-market="details" data-id="${p.id}">Detalhes / kit</button></td>`:''}</tr>`)):empty('Seu catálogo começa aqui. Cadastre um produto e registre a entrada do primeiro lote.');}
function posProducts(items){return items.length?items.map(p=>`<article class="card product-card"><span class="badge">${esc(p.brand)}</span><h3>${esc(p.name)}</h3><p>${esc(p.variant)}</p>${stockBadge(p)}<div class="product-price"><strong>${money(p.promo_price??p.price)}</strong><button data-add="${p.id}" ${Number(p.stock)===0?'disabled':''} aria-label="Adicionar ${esc(p.name)}">＋</button></div></article>`).join(''):empty('Nenhum produto disponível. Peça ao administrador para cadastrar produtos e lotes.');}
function customerTable(items){return items.length?table(['Cliente','CPF protegido','Pontos',''],items.map(c=>`<tr><td><strong>${esc(c.name)}</strong></td><td>${esc(c.cpf_masked)}</td><td><span class="badge">${number(c.points)} pontos</span></td><td><button class="secondary" data-market="account" data-id="${c.id}">Conta</button> <button class="secondary" data-market="card" data-id="${c.id}">Cartão QR</button></td></tr>`)):empty('Nenhum cliente encontrado. Cadastre clientes que queiram participar da fidelidade.');}
function matches(p,q){return `${p.name} ${p.brand} ${p.sku} ${p.variant}`.toLocaleLowerCase('pt-BR').includes(q.toLocaleLowerCase('pt-BR'));}
function bindPage(){
 $('#period')?.addEventListener('change',e=>{period=e.target.value;render().catch(e=>toast(e.message));});
 $('#custom-range')?.addEventListener('submit',e=>{e.preventDefault();const f=new FormData(e.target);customFrom=f.get('from');customTo=f.get('to');render().catch(e=>toast(e.message));});
 $('#product-search')?.addEventListener('input',e=>{productQuery=e.target.value;$('#product-table').innerHTML=productTable(products.filter(p=>matches(p,productQuery)));});
 $('#pos-search')?.addEventListener('input',e=>{posQuery=e.target.value;$('#pos-products').innerHTML=posProducts(products.filter(p=>matches(p,posQuery)));});
 $('#customer-search')?.addEventListener('submit',async e=>{e.preventDefault();try{const cpf=new FormData(e.target).get('cpf');const found=await api('/customers?cpf='+encodeURIComponent(cpf));$('#customers-table').innerHTML=customerTable(found);}catch(error){toast(error.message);}});
}
function renderCart(){
 const priorCustomer=selectedCustomer,priorPayment=selectedPayment;
 let total=0;const lines=[...cart].map(([id,qty])=>{const p=products.find(p=>p.id===id);if(!p)return '';total+=Number(p.promo_price??p.price)*qty;return `<div class="cart-item"><div><strong>${esc(p.name)}</strong><small>${esc(p.variant)} · ${money(p.promo_price??p.price)}</small></div><div class="quantity-control"><button data-qty="${id}" data-delta="-1" aria-label="Diminuir quantidade">−</button><span>${qty}</span><button data-qty="${id}" data-delta="1" aria-label="Aumentar quantidade">＋</button></div></div>`;}).join('');
 $('#cart').innerHTML=`<div class="card-head"><div><h3>Resumo da venda</h3><p>${cart.size} produto(s) selecionado(s)</p></div><span class="chip">Carrinho</span></div>${lines||empty('Adicione produtos para começar.')}<label>Cliente da fidelidade<select id="sale-customer"><option value="">Venda sem identificação</option>${customers.map(c=>`<option value="${c.id}">${esc(c.name)} · ${esc(c.cpf_masked)}</option>`).join('')}</select></label><button class="secondary" data-action="customer">＋ Cadastrar cliente</button><label>Forma de pagamento<select id="sale-payment"><option value="PIX">Pix</option><option value="CASH">Dinheiro</option><option value="CREDIT">Cartão de crédito</option><option value="DEBIT">Cartão de débito</option></select></label><label>Recompensa (uma por compra)<select id="sale-reward" ${!selectedCustomer?'disabled':''}><option value="">Sem resgate</option>${marketRewards.filter(r=>r.active).map(r=>`<option value="${r.id}">${esc(r.name)} · ${r.points_cost} pontos</option>`).join('')}</select></label><p class="note">${selectedReward?'Resgate selecionado: o valor final e a margem serão conferidos pelo servidor.':'Identifique o cliente para usar pontos.'}</p><div class="cart-total"><span>Total estimado</span><span>${money(total-(marketRewards.find(r=>r.id===selectedReward&&r.kind==='DISCOUNT')?.discount_value||0))}</span></div><p class="note">O registro confirma a venda. Não realiza cobrança nem emite nota fiscal.</p><button id="checkout" class="primary full" ${!cart.size||busy?'disabled':''}>${busy?'Confirmando…':'Confirmar venda'} <span>→</span></button><p id="checkout-error" class="error" role="alert"></p>`;
 $('#sale-customer').value=priorCustomer;$('#sale-payment').value=priorPayment;$('#sale-reward').value=selectedReward;
 $('#sale-customer').onchange=e=>{selectedCustomer=e.target.value;selectedReward='';requestKey=crypto.randomUUID();renderCart();};$('#sale-payment').onchange=e=>{selectedPayment=e.target.value;requestKey=crypto.randomUUID();};
 $('#sale-reward').onchange=e=>{selectedReward=e.target.value;requestKey=crypto.randomUUID();renderCart();};
 if(pendingSale){$('#sale-customer').disabled=true;$('#sale-payment').disabled=true;$('#sale-reward').disabled=true;}
 $('#checkout').onclick=checkout;
}
async function checkout(){
 if(busy||!cart.size)return;busy=true;$('#checkout').disabled=true;
 const payload=pendingSale||{requestKey,customerId:$('#sale-customer').value||null,paymentMethod:$('#sale-payment').value,items:[...cart].map(([productId,quantity])=>({productId,quantity})),rewardId:selectedReward||null};
 pendingSale=payload;sessionStorage.setItem('pendingSale',JSON.stringify({username:me.username,payload}));$('#sale-reward').disabled=true;$('#sale-customer').disabled=true;$('#sale-payment').disabled=true;
 try{const sale=await api('/sales',{method:'POST',body:payload});cart.clear();pendingSale=null;selectedReward='';sessionStorage.removeItem('pendingSale');selectedCustomer='';selectedPayment='PIX';requestKey=crypto.randomUUID();toast(`Venda #${sale.id.slice(0,8)} confirmada. ${number(sale.points)} pontos gerados.`);}
 catch(e){if(e.status&&e.status<500){pendingSale=null;sessionStorage.removeItem('pendingSale');$('#sale-reward').disabled=!selectedCustomer;$('#sale-customer').disabled=false;$('#sale-payment').disabled=false;}$('#checkout-error').textContent=e.message+' Tente novamente para confirmar o resultado da mesma venda.';busy=false;$('#checkout').disabled=false;return;}
 busy=false;await render();
}
const field=(label,name,type='text',extra='')=>`<label>${label}<input name="${name}" type="${type}" ${extra} required></label>`;
const productOptions=()=>products.map(p=>`<option value="${p.id}">${esc(p.name)} · ${esc(p.variant)}</option>`).join('');
let modalSubmit;
function openModal(title,fields,onSubmit){$('#modal-title').textContent=title;$('#modal-fields').innerHTML=fields;$('#modal-error').textContent='';modalSubmit=onSubmit;$('#modal').showModal();}
function closeModal(){if(!$('#modal-save').disabled)$('#modal').close();}
$('#close-modal').onclick=closeModal;$('#cancel-modal').onclick=closeModal;
$('#modal-form').addEventListener('submit',async e=>{e.preventDefault();$('#modal-save').disabled=true;$('#modal-error').textContent='';try{const message=await modalSubmit(Object.fromEntries(new FormData(e.target)));$('#modal').close();toast(typeof message==='string'?message:'Salvo com sucesso.');await render();}catch(error){$('#modal-error').textContent=error.message;}finally{$('#modal-save').disabled=false;}});
async function action(name){
 if(name.startsWith('market-'))return marketAction(name);
 if(pendingSale && name==='customer')return toast('Confirme a venda pendente antes de cadastrar outro cliente.');
 if(name==='go-sale')return navigate('pos');if(name==='go-products')return navigate('products');
 if(name==='product')openModal('Novo produto',field('Nome','name','text','maxlength="150"')+`<div class="form-row">${field('Marca','brand','text','maxlength="100"')}${field('SKU único','sku','text','maxlength="60"')}</div>`+field('Variação: sabor / peso','variant','text','maxlength="120"')+`<div class="form-row">${field('Preço de venda (R$)','price','number','min="0.01" max="999999.99" step="0.01"')}${field('Estoque mínimo','minStock','number','min="0" max="1000000" step="1"')}</div>`,f=>api('/products',{method:'POST',body:{...f,price:Number(f.price),minStock:Number(f.minStock)}}));
 if(name==='receipt'){
  products=(await api('/products')).filter(p=>p.kind==='SINGLE');if(!products.length)return toast('Cadastre um produto primeiro.');
  const suppliers=await api('/suppliers');openModal('Entrada de lote',`<label>Produto<select name="productId">${productOptions()}</select></label>`+`<label>Fornecedor do lote<select name="supplierId"><option value="">Usar fornecedor do produto</option>${options(suppliers,s=>s.name)}</select></label>`+field('Código do lote','code','text','maxlength="80"')+`<div class="form-row">${field('Validade','expiresOn','date',`min="${iso(new Date(Date.now()+86400000))}"`)}${field('Quantidade','quantity','number','min="1" max="1000000" step="1"')}</div>`+field('Custo unitário (R$)','unitCost','number','min="0" max="999999.99" step="0.01"'),f=>api('/receipts',{method:'POST',body:{...f,quantity:Number(f.quantity),unitCost:Number(f.unitCost),supplierId:f.supplierId||null}}));
 }
 if(name==='customer'){const referrers=await api('/customers');openModal('Novo cliente',`<p class="note">Cadastro opcional para fidelidade. Informe ao cliente a finalidade do uso do CPF. O CPF aparece mascarado nas consultas.</p>`+field('Nome','name','text','maxlength="150"')+field('CPF','cpf','text','inputmode="numeric" maxlength="14"')+optional('Contato (opcional)','contact','text','maxlength="160"')+check('Cliente autorizou lembretes de recompra','contactConsent')+`<label>Indicado por (opcional)<select name="referrerId"><option value="">Sem indicação</option>${options(referrers,c=>c.name)}</select></label>`,async f=>{const customer=await api('/customers',{method:'POST',body:{...f,contactConsent:f.contactConsent==='on',referrerId:f.referrerId||null}});if(page==='pos'){customers=await api('/customers');renderCart();$('#sale-customer').value=customer.id;selectedCustomer=customer.id;requestKey=crypto.randomUUID();}});}
 if(name==='user')openModal('Novo acesso',field('Nome completo','name','text','maxlength="120" autocomplete="off"')+
  optional('E-mail','email','email','maxlength="160" autocomplete="off"')+
  optional('Área','department','text','maxlength="100"')+field('Usuário','username','text','pattern="[a-zA-Z0-9._-]{3,60}" autocomplete="off"')+field('Senha (12 a 72 caracteres)','password','password','minlength="12" maxlength="72" autocomplete="new-password"')+'<label>Perfil<select name="role"><option value="SELLER">Vendedor</option><option value="MANAGER">Gerente</option><option value="ADMIN">Administrador</option></select></label>',f=>api('/users',{method:'POST',body:f}));
 if(name==='adjust'){
  const lots=await api('/lots');if(!lots.length)return toast('Registre um lote primeiro.');
  openModal('Ajustar estoque',`<p class="note">Use para perdas e correções de contagem. A quantidade é somada ao saldo atual. Ex.: −2 para remover duas unidades.</p><label>Lote<select name="lotId">${lots.map(l=>`<option value="${l.id}">${esc(l.name)} · ${esc(l.code)} (${l.quantity} un.)</option>`).join('')}</select></label>`+field('Quantidade de ajuste','quantity','number','min="-1000000" max="1000000" step="1"')+'<label>Tipo<select name="kind"><option value="COUNT">Correção de contagem</option><option value="LOSS">Perda</option><option value="DAMAGE">Avaria</option><option value="SAMPLE">Amostra</option><option value="RETURN">Devolução de entrada</option><option value="EXPIRED">Vencimento</option></select></label>'+field('Motivo','reason','text','minlength="5" maxlength="120"'),f=>api('/adjustments',{method:'POST',body:{...f,quantity:Number(f.quantity)}}));
 }
}
$('#page-content').addEventListener('click',async e=>{
 try{
  const target=e.target.closest('button');if(!target||busy)return;
  if(target.dataset.action)await action(target.dataset.action);
  if(target.dataset.market)await marketButton(target);
  if(target.dataset.add || target.dataset.qty){
   if(pendingSale)return toast('Confirme o resultado da venda pendente antes de alterar o carrinho.');
   const id=target.dataset.add||target.dataset.qty;const p=products.find(p=>p.id===id),next=(cart.get(id)||0)+Number(target.dataset.delta||1);
   if(next>Number(p.stock))return toast('Quantidade maior que o estoque disponível.');
   if(next<=0)cart.delete(id);else cart.set(id,next);requestKey=crypto.randomUUID();renderCart();
  }
  if(target.dataset.cancel)openModal('Cancelar esta venda?',`<p class="note">A venda será cancelada, os itens voltarão aos lotes de origem e os pontos serão estornados. Isso não estorna pagamentos em operadoras.</p>`,()=>api(`/sales/${target.dataset.cancel}/cancel`,{method:'POST'}));
 }catch(error){toast(error.message);}
});
start().catch(e=>toast('Falha na conexão: '+e.message));
