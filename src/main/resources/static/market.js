'use strict';
const marketTitles={inventory:'Reposição e validade',loyalty:'Programa de fidelidade',cash:'Caixa',reports:'Relatórios',opportunities:'Campanhas e recompra',audit:'Auditoria'};
Object.assign(titles,marketTitles);
let marketSettings,marketReportFrom,marketReportTo;
const optional=(label,name,type='text',extra='')=>`<label>${label}<input name="${name}" type="${type}" ${extra}></label>`;
const check=(label,name,checked=false)=>`<label class="check-label"><input type="checkbox" name="${name}" ${checked?'checked':''}> ${label}</label>`;
const options=(items,label,selected='')=>items.map(i=>`<option value="${i.id}" ${i.id===selected?'selected':''}>${esc(label(i))}</option>`).join('');
const inputNum=(f,key)=>f[key]===''||f[key]===undefined?null:Number(f[key]);
async function renderMarket(){
 if(page==='inventory'){
  const d=await api('/inventory');
  return heading('Menos perdas. Mais disponibilidade.','Reposição baseada nos últimos 30 dias, prazo do fornecedor e estoque mínimo.','<button class="secondary" data-action="market-supplier">＋ Fornecedor</button><button class="primary" data-action="market-count">Inventário físico</button>')+
   `<section class="card"><h3>Sugestão por sabor e tamanho</h3><p class="note">Meta = maior entre estoque mínimo e demanda média × (prazo de entrega + dias de revisão). Histórico curto exige revisão humana.</p>${d.replenishment.length?table(['Variação','Saldo','Vendidos / 30d','Fornecedor / prazo','Cobertura','Comprar'],d.replenishment.map(p=>`<tr><td>${productName(p)}${p.stagnant?'<span class="badge warn">Parado há 30+ dias / sem vendas</span>':''}${p.risk_of_stockout?'<span class="badge bad">Risco de ruptura</span>':''}</td><td>${stockBadge(p)}</td><td>${number(p.sold_30_days)}</td><td>${esc(p.supplier_name)}<small>${p.lead_days} dias</small></td><td>${p.coverage_days===null?'Sem histórico':number(p.coverage_days)+' dias'}</td><td><strong>${number(p.suggested_purchase)} un.</strong></td></tr>`)):empty('Cadastre os produtos e registre suas primeiras entradas.')}</section>`+
   `<section class="card alerts"><h3>Validades · alertas em ${d.alert_days.join(', ')} dias</h3>${d.expiry_lots.length?table(['Produto / lote','Validade','Janela','Saldo','Custo em risco',''],d.expiry_lots.map(l=>`<tr><td><strong>${esc(l.name)}</strong><small>${esc(l.variant)} · ${esc(l.code)}</small></td><td>${date(l.expires_on)}</td><td><span class="badge ${l.days_remaining<=0?'bad':'warn'}">${l.days_remaining<=0?'Bloqueado':l.alert_window+' dias'}</span></td><td>${l.quantity}</td><td>${money(l.cost_at_risk)}</td><td><button class="secondary" data-market="trace" data-id="${l.id}">Rastrear</button></td></tr>`)):empty('Nenhum lote dentro das janelas de alerta.')}</section>`;
 }
 if(page==='loyalty'){
  const [s,rewards,rules]=await Promise.all([api('/settings'),api('/rewards'),api('/category-rules')]);marketSettings=s;
  return heading('Fidelidade com regras claras.','Configuração da loja, saldo com validade e recompensas controladas.','<button class="secondary" data-action="market-settings">Editar regras</button><button class="primary" data-action="market-reward">＋ Recompensa</button>')+
   `<div class="info-box"><strong>${number(s.points_rate)} ponto(s) por R$ 1 · validade de ${s.points_valid_days} dias</strong><br>Base: ${s.points_basis==='NET'?'valor efetivamente pago':'valor antes do desconto de recompensa'}. Promoções ${s.allow_promo_points?'pontuam':'não pontuam'}. Recompensas ${s.stack_promotions?'acumulam':'não acumulam'} com promoções.<br>Uma recompensa por venda. Limite de desconto: ${number(s.max_discount_pct)}%. Margem bruta mínima no resgate: ${number(s.min_margin_pct)}%. Regras novas afetam apenas compras futuras.<br>Indicação: ${number(s.referral_points)} pontos na primeira compra válida a partir de ${money(s.referral_min_purchase)}. Valor zero desativa o bônus.</div>`+
   `<section class="card"><h3>Recompensas</h3>${rewards.length?table(['Recompensa','Tipo','Pontos','Benefício','Compra mínima','Estado',''],rewards.map(r=>`<tr><td>${esc(r.name)}</td><td>${esc({DISCOUNT:'Desconto',PRODUCT:'Produto',GIFT:'Brinde'}[r.kind])}</td><td>${number(r.points_cost)}</td><td>${r.kind==='DISCOUNT'?money(r.discount_value):esc(r.product_name)}</td><td>${money(r.min_spend)}</td><td>${r.active?'Ativa':'Inativa'}</td><td><button class="secondary" data-market="toggle-reward" data-id="${r.id}" data-active="${!r.active}">${r.active?'Pausar':'Ativar'}</button></td></tr>`)):empty('Crie uma recompensa de desconto, produto ou brinde. Nenhum benefício é ativado automaticamente.')}</section>`+
   `<section class="card alerts"><div class="card-head"><div><h3>Pontuação por categoria</h3><p>A regra do produto tem prioridade sobre a categoria e a regra geral.</p></div><button class="secondary" data-action="market-category">＋ Regra de categoria</button></div>${rules.length?table(['Categoria','Pontos por R$ 1'],rules.map(r=>`<tr><td>${esc(r.category)}</td><td>${number(r.points_rate)}</td></tr>`)):empty('Todas as categorias usam a pontuação geral, salvo exceções por produto.')}</section>`;
 }
 if(page==='cash'){
  const sessions=await api('/cash');const current=sessions.find(s=>s.owner===me.username&&!s.closed_at);
  return heading('Caixa conferido, dia tranquilo.','Um caixa por operador. Dinheiro exige caixa aberto; Pix e cartões também são registrados. ',!current?'<button class="primary" data-action="market-cash-open">Abrir meu caixa</button>':'')+
   (current?`<div class="info-box"><strong>Seu caixa está aberto</strong><br>Dinheiro esperado: ${money(current.current_expected_cash)}. Valor inicial: ${money(current.opening_cash)}.<button class="secondary" data-market="cash-close" data-id="${current.id}">Fechar e conferir</button></div>`:'<div class="info-box">Você está sem caixa aberto. Abra um caixa antes de receber ou devolver dinheiro.</div>')+
   `<section class="card">${sessions.length?table(['Operador / abertura','Inicial','Movimento por meio','Dinheiro esperado','Conferido / diferença','Estado'],sessions.map(s=>`<tr><td><strong>${esc(s.owner)}</strong><small>${date(s.opened_at)}</small></td><td>${money(s.opening_cash)}</td><td>${s.totals.map(t=>`${esc(t.payment_method)}: ${money(t.net_total)}`).join('<br>')||'Sem movimento'}</td><td>${money(s.closed_at?s.expected_cash:s.current_expected_cash)}</td><td>${s.closed_at?`${money(s.counted_cash)}<small>Diferença ${money(s.difference)}</small>`:'—'}</td><td><span class="badge">${s.closed_at?'Fechado':'Aberto'}</span></td></tr>`)):empty('Nenhum caixa registrado.')}</section>`;
 }
 if(page==='reports'){
  const today=new Date();marketReportFrom??=iso(new Date(today.getFullYear(),today.getMonth(),1));marketReportTo??=iso(today);
  const d=await api(`/reports?from=${marketReportFrom}&to=${marketReportTo}`);
  const {buyers,repeat_buyers}=d.period_repeat;
  const rate=buyers?number(100*repeat_buyers/buyers)+'%':'—';
  const watch=d.inventory.replenishment.filter(p=>p.risk_of_stockout||p.stagnant);
  const lossLabels={LOSS:'Perda',DAMAGE:'Avaria',SAMPLE:'Amostra',EXPIRED:'Vencimento',RETURN_LOSS:'Devolução sem reintegração'};
  return heading('Decisões com contexto.','Margens após descontos e devoluções; fidelidade e comportamento de compra.')+
   `<form id="market-report-range" class="period-custom"><label>De<input type="date" name="from" value="${marketReportFrom}" required></label><label>Até<input type="date" name="to" value="${marketReportTo}" required></label><button class="secondary">Aplicar período</button></form>`+
   `<div class="metrics"><article class="card"><p class="metric-label">Pontos disponíveis agora</p><strong class="metric-value">${number(d.point_balances.pending_points)}</strong></article><article class="card"><p class="metric-label">Pontos em pendência</p><strong class="metric-value">${number(d.point_balances.pending_debt)}</strong></article><article class="card"><p class="metric-label">Clientes que recompraram no período</p><strong class="metric-value">${number(repeat_buyers)}</strong></article><article class="card"><p class="metric-label">Recompra entre compradores identificados</p><strong class="metric-value">${rate}</strong><p class="note">${number(repeat_buyers)} de ${number(buyers)} compradores no período. Conta compras em dias distintos e exclui reposições de troca.</p></article></div>`+
   `<section class="card"><h3>Margem por produto / kit no período</h3><p class="note">Preços promocionais já reduzem o valor de venda. Brindes aparecem com receita zero e seu custo. Descontos e recompensas já reduzem a receita. A devolução sem reintegração é demonstrada separadamente como perda, não como estoque recuperado.</p>${d.margins.length?table(['Produto','Unidades líquidas','Desconto de pontos','Receita líquida','Custo vendido','Margem R$ / %'],d.margins.map(m=>`<tr><td><strong>${esc(m.name)}</strong><small>${esc(m.variant)}</small></td><td>${number(m.units)}</td><td>${money(m.discounts)}</td><td>${money(m.revenue)}</td><td>${money(m.cost)}</td><td>${money(m.gross_profit)}<small>${m.margin_pct===null?'Sem receita':number(m.margin_pct)+'%'}</small></td></tr>`)):empty('Sem vendas no período.')}</section>`+
   `<div class="dashboard-grid alerts"><section class="card"><h3>Movimentação de pontos no período</h3>${d.point_events.length?table(['Evento','Pontos'],d.point_events.map(e=>`<tr><td>${loyaltyLabel(e.kind)}</td><td>${number(e.points)}</td></tr>`)):empty('Sem movimento de pontos.')}</section><section class="card"><h3>Perdas registradas no período</h3>${d.losses.length?table(['Motivo','Unidades','Custo'],d.losses.map(l=>`<tr><td>${esc(lossLabels[l.kind]??l.kind)}</td><td>${number(l.units)}</td><td>${money(l.cost)}</td></tr>`)):empty('Nenhuma perda classificada no período.')}</section></div>`+
   `<section class="card alerts"><h3>Produtos parados e risco de ruptura</h3><p class="note">Posição atual por variação, com demanda dos últimos 30 dias.</p>${watch.length?table(['Variação','Disponível','Vendas em 30 dias','Situação'],watch.map(p=>`<tr><td><strong>${esc(p.name)}</strong><small>${esc(p.variant)}</small></td><td>${number(p.stock)}</td><td>${number(p.sold_30_days)}</td><td>${[p.risk_of_stockout?'Risco de ruptura':'',p.stagnant?'Produto parado':''].filter(Boolean).join(' · ')}</td></tr>`)):empty('Nenhuma variação em risco ou parada.')}</section>`+
   `<section class="card alerts"><h3>Frequência e clientes inativos · histórico completo</h3>${d.customers.length?table(['Cliente','Compras','Última compra','Intervalo médio','Total gasto','Situação'],d.customers.map(c=>`<tr><td>${esc(c.name)}</td><td>${number(c.purchases)}</td><td>${date(c.last_purchase)}</td><td>${c.average_interval_days===null?'—':number(c.average_interval_days)+' dias'}</td><td>${money(c.spent)}</td><td>${c.inactive?'<span class="badge warn">Sem recompra</span>':'—'}</td></tr>`)):empty('Nenhum cliente cadastrado.')}</section>`+
   `<section class="card alerts"><h3>Compras identificadas e anônimas no período</h3>${table(['Grupo','Compras','Receita'],d.cohorts.map(c=>`<tr><td>${c.cohort==='LOYALTY'?'Cliente identificado':'Sem identificação'}</td><td>${number(c.purchases)}</td><td>${money(c.revenue)}</td></tr>`))}<p class="note">Os grupos têm perfis diferentes. A comparação descritiva não atribui aumento de vendas ao programa de pontos.</p></section>`;
 }
 if(page==='opportunities'){
  const [d,campaigns]=await Promise.all([api('/opportunities'),api('/campaigns')]);
  return heading('Um bom motivo para voltar.','Hipóteses para testar com a loja. Sugestões não ativam campanhas nem enviam mensagens.','<button class="primary" data-action="market-campaign">＋ Campanha de pontos</button>')+
   `<section class="card"><h3>Oportunidades de estoque</h3><p class="note">Produtos parados ou com lotes vencendo em 90 dias, acima da margem mínima. A campanha revalida a margem efetiva na venda.</p>${d.campaign_suggestions.length?table(['Produto','Motivo','Margem estimada','Sugestão'],d.campaign_suggestions.map(p=>`<tr><td><strong>${esc(p.name)}</strong><small>${esc(p.variant)}</small></td><td>${esc(p.reason)}</td><td>${number(p.margin_pct)}%</td><td>${p.suggested_multiplier}× pontos</td></tr>`)):empty('Sem oportunidades dentro das regras atuais.')}</section>`+
   `<section class="card alerts"><h3>Campanhas cadastradas</h3>${campaigns.length?table(['Campanha / produto','Período','Multiplicador','Margem mínima',''],campaigns.map(c=>`<tr><td><strong>${esc(c.name)}</strong><small>${esc(c.product_name)}</small></td><td>${date(c.starts_on)} a ${date(c.ends_on)}</td><td>${number(c.multiplier)}×</td><td>${number(c.min_margin_pct)}%</td><td><button class="secondary" data-market="toggle-campaign" data-id="${c.id}" data-active="${!c.active}">${c.active?'Pausar':'Ativar'}</button></td></tr>`)):empty('Nenhuma campanha criada.')}</section>`+
   `<section class="card alerts"><h3>Lembretes de recompra autorizados</h3><p class="note">Estimados por pelo menos duas compras em dias diferentes. Apenas contatos com autorização são incluídos. Nenhuma mensagem é enviada pelo sistema.</p>${d.reorder_reminders.length?table(['Cliente','Contato autorizado','Última compra','Intervalo','Sugestão de contato'],d.reorder_reminders.map(c=>`<tr><td>${esc(c.name)}</td><td>${esc(c.contact)}</td><td>${date(c.last_purchase)}</td><td>${c.interval_days} dias</td><td>${date(c.suggested_date)}</td></tr>`)):empty('Nenhum lembrete previsto com autorização e histórico suficientes.')}</section>`;
 }
 if(page==='audit'){
  const rows=await api('/audit');return heading('Histórico de decisões.','Últimas 300 alterações registradas, com responsável.')+`<section class="card">${rows.length?table(['Quando','Entidade','Ação','Descrição','Responsável'],rows.map(r=>`<tr><td>${date(r.created_at)}</td><td>${esc(r.entity)}</td><td>${esc(r.action)}</td><td>${esc(r.description)}</td><td>${esc(r.actor)}</td></tr>`)):empty('Nenhuma alteração registrada.')}</section>`;
 }
}
function loyaltyLabel(kind){return ({EARN:'Pontos de compra',REFERRAL:'Indicação',REDEEM:'Resgate',RESTORE:'Resgate estornado',REVERSE:'Pontos estornados',EXPIRE:'Expiração',LEGACY:'Saldo anterior'})[kind]||esc(kind);}
function bindMarket(){
 $('#market-report-range')?.addEventListener('submit',e=>{e.preventDefault();const f=new FormData(e.target);marketReportFrom=f.get('from');marketReportTo=f.get('to');render().catch(e=>toast(e.message));});
 $('#pos-search')?.addEventListener('keydown',e=>{if(e.key!=='Enter')return;e.preventDefault();const code=e.target.value.trim();const found=products.find(p=>p.active&&(p.barcode===code||p.sku===code));if(!found)return toast('Código não encontrado.');if((cart.get(found.id)||0)>=Number(found.stock))return toast('Sem saldo disponível.');if(pendingSale)return toast('Confirme a venda pendente.');cart.set(found.id,(cart.get(found.id)||0)+1);requestKey=crypto.randomUUID();posQuery='';e.target.value='';$('#pos-products').innerHTML=posProducts(products.filter(p=>p.active));renderCart();});
}
async function marketAction(actionName){
 const name=actionName.replace('market-','');
 if(name==='supplier')return openModal('Novo fornecedor',field('Nome','name','text','maxlength="150"')+field('Prazo de entrega (dias)','leadDays','number','min="0" max="365" value="7"'),f=>api('/suppliers',{method:'POST',body:{...f,leadDays:Number(f.leadDays)}}));
 if(name==='category')return openModal('Pontuação por categoria',field('Categoria exata do cadastro','category','text','maxlength="100"')+field('Pontos por R$ 1','pointsRate','number','min="0" max="100" step="0.01"'),f=>api('/category-rules',{method:'POST',body:{...f,pointsRate:Number(f.pointsRate)}}));
 if(name==='reward'){
  const p=await api('/products');
  return openModal('Nova recompensa',field('Nome','name','text','maxlength="150"')+'<label>Benefício<select name="kind"><option value="DISCOUNT">Desconto em reais</option><option value="PRODUCT">Produto</option><option value="GIFT">Brinde</option></select></label>'+field('Pontos necessários','pointsCost','number','min="1" max="100000000" value="500"')+optional('Valor do desconto (apenas desconto)','discountValue','number','min="0.01" max="999999.99" step="0.01" value="15"')+`<label>Produto / brinde (apenas esses tipos)<select name="productId"><option value="">Selecione</option>${options(p.filter(p=>p.active),p=>p.name+' · '+p.variant)}</select></label>`+field('Compra mínima (R$)','minSpend','number','min="0" step="0.01" value="0"')+check('Ativa','active',true),f=>api('/rewards',{method:'POST',body:{...f,pointsCost:Number(f.pointsCost),discountValue:f.kind==='DISCOUNT'?inputNum(f,'discountValue'):null,productId:f.kind==='DISCOUNT'?null:f.productId||null,minSpend:Number(f.minSpend),active:f.active==='on'}}));
 }
 if(name==='settings'){
  const s=await api('/settings');
  const n=(label,name,key,extra='')=>field(label,name,'number',`value="${s[key]}" ${extra}`);
  return openModal('Regras da loja',n('Pontos por R$ 1','pointsRate','points_rate','min="0" max="100" step="0.01"')+`<div class="form-row">${n('Validade dos pontos (dias)','pointsValidDays','points_valid_days','min="1" max="3650"')}${n('Aviso de pontos a vencer (dias)','expiryNoticeDays','expiry_notice_days','min="1" max="365"')}</div>`+field('Alertas de lote (dias separados por vírgula)','alertDays','text',`value="${s.alert_days}" pattern="[0-9, ]+"`)+`<label>Base dos pontos<select name="pointsBasis"><option value="NET" ${s.points_basis==='NET'?'selected':''}>Valor pago após recompensa</option><option value="GROSS" ${s.points_basis==='GROSS'?'selected':''}>Valor antes do desconto de recompensa</option></select></label>`+check('Produtos em promoção pontuam','allowPromoPoints',s.allow_promo_points)+check('Recompensa acumula com promoção','stackPromotions',s.stack_promotions)+`<div class="form-row">${n('Limite de desconto (%)','maxDiscountPct','max_discount_pct','min="0" max="100" step="0.01"')}${n('Margem mínima no resgate (%)','minMarginPct','min_margin_pct','min="0" max="100" step="0.01"')}</div>`+n('Bônus de indicação (0 = desativado)','referralPoints','referral_points','min="0" max="1000000"')+n('Primeira compra mínima do indicado (R$)','referralMinPurchase','referral_min_purchase','min="0" step="0.01"')+n('Horizonte de revisão de estoque (dias)','reviewDays','review_days','min="1" max="90"')+n('Inatividade após (dias)','inactiveDays','inactive_days','min="1" max="365"'),f=>api('/settings',{method:'PUT',body:{pointsRate:Number(f.pointsRate),pointsValidDays:Number(f.pointsValidDays),expiryNoticeDays:Number(f.expiryNoticeDays),alertDays:f.alertDays.split(',').map(v=>Number(v.trim())),allowPromoPoints:f.allowPromoPoints==='on',stackPromotions:f.stackPromotions==='on',pointsBasis:f.pointsBasis,maxDiscountPct:Number(f.maxDiscountPct),minMarginPct:Number(f.minMarginPct),referralPoints:Number(f.referralPoints),referralMinPurchase:Number(f.referralMinPurchase),reviewDays:Number(f.reviewDays),inactiveDays:Number(f.inactiveDays)}}));
 }
 if(name==='campaign'){
  const products=await api('/products');
  return openModal('Campanha de pontos',field('Nome','name','text','maxlength="150"')+`<label>Produto<select name="productId">${options(products.filter(p=>p.active),p=>p.name+' · '+p.variant)}</select></label>`+field('Multiplicador','multiplier','number','min="1" max="10" step="0.1" value="2"')+`<div class="form-row">${field('Início','startsOn','date',`value="${iso(new Date())}"`)}${field('Fim','endsOn','date')}</div>`+field('Margem mínima (%)','minMarginPct','number','min="0" max="100" value="20" step="0.01"')+check('Ativa','active',true),f=>api('/campaigns',{method:'POST',body:{...f,multiplier:Number(f.multiplier),minMarginPct:Number(f.minMarginPct),active:f.active==='on'}}));
 }
 if(name==='cash-open')return openModal('Abrir meu caixa',field('Dinheiro inicial (R$)','openingCash','number','min="0" max="999999.99" step="0.01" value="0"'),f=>api('/cash/open',{method:'POST',body:{openingCash:Number(f.openingCash)}}));
 if(name==='count'){
  const lots=await api('/lots');if(!lots.length)return toast('Cadastre lotes primeiro.');
  return openModal('Inventário físico',`<p class="note">Se houver venda após carregar a contagem, a operação será recusada para evitar sobrescrever o saldo.</p><label>Lote<select name="lotId">${options(lots,l=>`${l.name} · ${l.code} — saldo ${l.quantity}`)}</select></label>`+field('Quantidade contada','countedQuantity','number','min="0" max="1000000"')+field('Motivo','reason','text','minlength="5" maxlength="120"'),f=>api('/inventory/count',{method:'POST',body:{...f,countedQuantity:Number(f.countedQuantity),expectedQuantity:Number(lots.find(l=>l.id===f.lotId).quantity)}}));
 }
}
async function marketButton(b){
 const id=b.dataset.id;
 if(b.dataset.market==='cash-close')return openModal('Fechar meu caixa',field('Dinheiro contado (R$)','countedCash','number','min="0" max="999999.99" step="0.01"'),f=>api(`/cash/${id}/close`,{method:'POST',body:{countedCash:Number(f.countedCash)}}));
 if(b.dataset.market==='toggle-reward'||b.dataset.market==='toggle-campaign'){await api(`/${b.dataset.market==='toggle-reward'?'rewards':'campaigns'}/${id}/active?active=${b.dataset.active}`,{method:'PUT'});return render();}
 if(b.dataset.market==='trace'){
  const rows=await api(`/lots/${id}/trace`);return openModal('Rastreabilidade do lote',rows.length?table(['Cliente','Venda / data','Unidades / devolvidas','Contato autorizado'],rows.map(r=>`<tr><td><strong>${esc(r.name||'Sem identificação')}</strong><small>${esc(r.cpf_masked)}</small></td><td>#${r.sale_id.slice(0,8)}<small>${date(r.created_at)}</small></td><td>${r.quantity} / ${r.returned_quantity}</td><td>${esc(r.contact||'Não autorizado / não informado')}</td></tr>`)):empty('Este lote ainda não teve vendas.'),async()=>{});
 }
 if(b.dataset.market==='details'){
  const [all,suppliers,components]=await Promise.all([api('/products'),api('/suppliers'),api(`/products/${id}/components`)]);const p=all.find(p=>p.id===id);
  openModal('Detalhes da variação',field('Categoria','category','text',`value="${esc(p.category)}" maxlength="100"`)+`<div class="form-row">${optional('Sabor','flavor','text',`value="${esc(p.flavor)}" maxlength="100"`)}${optional('Peso / volume','weightLabel','text',`value="${esc(p.weight_label)}" maxlength="60"`)}</div>`+optional('Apresentação (pó, cápsulas, unidade)','presentation','text',`value="${esc(p.presentation)}" maxlength="100"`)+optional('Código de barras','barcode','text',`value="${esc(p.barcode)}" maxlength="80"`)+`<label>Fornecedor principal<select name="supplierId"><option value="">Não informado</option>${options(suppliers,s=>s.name,p.supplier_id)}</select></label>`+field('Prazo sem fornecedor (dias)','leadDays','number',`value="${p.lead_days}" min="0" max="365"`)+optional('Pontos por R$ 1 (vazio = categoria/geral)','pointsRate','number',`value="${p.points_rate??''}" min="0" max="100" step="0.01"`)+optional('Preço promocional (vazio = sem promoção)','promoPrice','number',`value="${p.promo_price??''}" min="0.01" step="0.01"`)+`<label>Tipo<select name="kind"><option value="SINGLE" ${p.kind==='SINGLE'?'selected':''}>Produto simples</option><option value="KIT" ${p.kind==='KIT'?'selected':''}>Kit de componentes</option></select></label><p class="note">Para kits, selecione os componentes. Não é permitido transformar em kit um produto que já possui lotes.</p><div class="kit-components">${all.filter(c=>c.kind==='SINGLE'&&c.id!==id).map(c=>`<label>${esc(c.name)} · ${esc(c.variant)}<input name="component_${c.id}" type="number" min="0" max="1000" value="${components.find(k=>k.product_id===c.id)?.quantity||0}"></label>`).join('')}</div>`+check('Ativo para venda','active',p.active),f=>api(`/products/${id}/details`,{method:'PUT',body:{category:f.category,flavor:f.flavor,weightLabel:f.weightLabel,presentation:f.presentation,barcode:f.barcode,supplierId:f.supplierId||null,leadDays:Number(f.leadDays),pointsRate:inputNum(f,'pointsRate'),promoPrice:inputNum(f,'promoPrice'),kind:f.kind,active:f.active==='on',components:f.kind==='KIT'?Object.entries(f).filter(([key,value])=>key.startsWith('component_')&&Number(value)>0).map(([key,value])=>({productId:key.slice(10),quantity:Number(value)})):[]}}));
 }
 if(b.dataset.market==='account'){
  const d=await api(`/customers/${id}/account`),c=d.customer;
  return openModal('Conta de '+c.name,`<div class="info-box"><strong>${number(c.points)} pontos disponíveis</strong> · pendência ${number(c.points_debt)}<br>${esc(c.cpf_masked)}<br>${d.expiring.map(g=>`${number(g.remaining)} pontos vencem em ${date(g.expires_on)}`).join('<br>')||'Sem pontos próximos do vencimento.'}</div><h3>Extrato</h3>${table(['Evento','Pontos','Data'],d.entries.map(e=>`<tr><td>${loyaltyLabel(e.kind)}</td><td>${number(e.amount)}</td><td>${date(e.created_at)}</td></tr>`))}<h3>Preferências observadas</h3>${d.preferences.map(p=>`<p class="note">${esc(p.name)} · ${esc(p.flavor||p.variant)} — ${p.units} un.</p>`).join('')||empty('Sem histórico de compras.')}<h3>Compras</h3>${table(['Venda','Data','Pago / devolvido'],d.history.map(s=>`<tr><td>#${s.id.slice(0,8)}</td><td>${date(s.created_at)}</td><td>${money(s.total)} / ${money(s.refunded_total)}</td></tr>`))}<h3>Recompensas utilizadas</h3>${d.redemptions.map(r=>`<p class="note">${esc(r.name)} · ${r.points} pontos (${r.restored_points} estornados)</p>`).join('')||empty('Sem resgates.')}<h3>Preferência de contato</h3>${optional('Contato','contact','text',`value="${esc(c.contact)}" maxlength="160"`)}${check('Cliente autorizou lembretes de recompra','contactConsent',c.contact_consent)}`,f=>api(`/customers/${id}/contact`,{method:'PUT',body:{contact:f.contact,contactConsent:f.contactConsent==='on'}}));
 }
 if(b.dataset.market==='card'){
  const d=await api(`/customers/${id}/card`,{method:'POST'});const link=location.origin+'/card.html#'+d.token;
  return openModal('Cartão digital',`<p class="note">O link dá acesso ao saldo e extrato. Compartilhe somente com o cliente. A renovação invalida o link anterior.</p><img class="qr-image" src="/api/public/cards/${d.token}/qr" alt="QR Code do cartão digital"><p class="card-link"><a href="${link}" target="_blank" rel="noopener noreferrer">Abrir cartão digital ↗</a></p><label>Link para compartilhar<input readonly value="${esc(link)}"></label><button type="button" class="secondary" data-market="rotate-card" data-id="${id}">Renovar link</button>`,async()=>{});
 }
 if(b.dataset.market==='rotate-card'){await api(`/customers/${id}/card?rotate=true`,{method:'POST'});$('#modal').close();toast('Link anterior invalidado. Abra o cartão para obter o novo link.');return;}
 if(b.dataset.market==='sale')return saleDialog(id);
}

async function saleDialog(id) {
 const detail=await api(`/sales/${id}`), sale=detail.sale;
 const returnKey='pendingReturn_'+me.username+'_'+id;
 const exchangeKey='pendingExchange_'+me.username+'_'+id;
 let pending;
 for(const [key,endpoint] of [[returnKey,'returns'],[exchangeKey,'exchanges']]){
  try{
   const body=JSON.parse(sessionStorage.getItem(key)||'null');
   if(body){pending={key,endpoint,body};break;}
  }catch{}
 }
 const editable=me.admin&&!sale.cancelled_at;
 const productsForExchange=editable?await api('/products'):[];
 const activeProducts=productsForExchange.filter(p=>p.active);
 const lines=table(['Produto','Vendido / devolvido','Pago','Devolver'], detail.lines.map(line=>`<tr>
   <td><strong>${esc(line.name)}</strong><small>${esc(line.variant)}${line.is_reward?' · Recompensa':''}</small></td>
   <td>${line.quantity} / ${line.returned_quantity}</td><td>${money(line.net_total)}</td>
   <td>${editable&&line.quantity>line.returned_quantity?`<input aria-label="Devolver ${esc(line.name)}" name="return_${line.id}" type="number" min="0" max="${line.quantity-line.returned_quantity}" value="0">`:'—'}</td>
  </tr>`));
 const editor=editable?`<label>Operação<select name="operation">
   <option value="returns">Devolução</option>
   ${activeProducts.length?'<option value="exchanges">Troca</option>':''}
  </select></label>
  ${field('Motivo','reason','text','minlength="5" maxlength="160" value="Devolução solicitada pelo cliente"')}
  ${check('Itens lacrados e aptos: reintegrar aos lotes originais','restock',true)}
  <fieldset id="exchange-products" hidden disabled>
   <legend>Produtos de reposição</legend>
   <div id="exchange-lines"></div><button type="button" class="secondary" id="exchange-add">Adicionar produto</button>
   <label>Pagamento da reposição<select name="exchangePayment"><option value="PIX">Pix</option><option value="CASH">Dinheiro</option><option value="CREDIT">Crédito</option><option value="DEBIT">Débito</option></select></label>
   <p class="note">A troca registra a devolução no meio original e a nova venda no meio escolhido. A diferença aparece no histórico da troca.</p>
  </fieldset>`:'';
 const returns=detail.returns.map(r=>`<p class="note">${date(r.created_at)} · ${esc(r.reason)} · ${money(r.refund)} · ${esc(r.actor)}</p>`).join('');
 const exchanges=(detail.exchanges??[]).map(e=>`<p class="note">
  Venda original #${esc(e.original_sale_id.slice(0,8))} · Reposição #${esc(e.replacement_sale_id.slice(0,8))}
  <br>Reembolso ${money(e.refund)} · Reposição ${money(e.replacement_total)} · Diferença ${money(e.difference)}
 </p>`).join('');
 openModal('Venda #'+id.slice(0,8),`<p id="pending-sale-operation" class="note"></p><p class="note">Pago: ${money(sale.total)} · Devolvido: ${money(sale.refunded_total)}</p>
  <fieldset id="sale-operation">${lines}${editor}</fieldset>
  <h3>Devoluções anteriores</h3>${returns||empty('Nenhuma devolução.')}
  <h3>Trocas vinculadas</h3>${exchanges||empty('Nenhuma troca.')}`, async form=>{
  if(!pending){
   if(!editable)return;
   const items=Object.entries(form).filter(([key,value])=>key.startsWith('return_')&&Number(value)>0)
     .map(([key,value])=>({lineId:key.slice(7),quantity:Number(value)}));
   if(!items.length)throw new Error('Informe ao menos um item a devolver.');
   const common={requestKey:crypto.randomUUID(),reason:form.reason,restock:form.restock==='on'};
   if(form.operation==='exchanges'){
    const replacementItems=Object.entries(form).filter(([key])=>key.startsWith('replacement_'))
      .map(([key,productId])=>({productId,quantity:Number(form['quantity_'+key.slice(12)])}));
    pending={key:exchangeKey,endpoint:'exchanges',body:{...common,returnedItems:items,replacementItems,paymentMethod:form.exchangePayment}};
   }else pending={key:returnKey,endpoint:'returns',body:{...common,items}};
   sessionStorage.setItem(pending.key,JSON.stringify(pending.body));
   updatePending();
  }
  try{
   const result=await api(`/sales/${id}/${pending.endpoint}`,{method:'POST',body:pending.body});
   const exchange=pending.endpoint==='exchanges';
   sessionStorage.removeItem(pending.key);
   pending=null;
   if(exchange)return 'Troca registrada. Diferença: '+money(result.difference)+'.';
  }catch(error){
   if(error.status&&error.status<500){sessionStorage.removeItem(pending.key);pending=null;updatePending();}
   throw error;
  }
 });
 function updatePending(){
  $('#sale-operation').disabled=Boolean(pending);
  $('#pending-sale-operation').textContent=pending?'Há uma tentativa pendente. Salve para recuperar o resultado.':'';
 }
 updatePending();
 if(!editable)return;
 const operation=$('#modal [name=operation]'),fieldset=$('#exchange-products'),replacementLines=$('#exchange-lines');
 let nextLine=0;
 function addReplacement(){
  if(replacementLines.children.length>=100)return;
  const line=nextLine++;
  const row=document.createElement('div');
  row.className='form-row';
  row.innerHTML=`<label>Produto de reposição<select name="replacement_${line}" required><option value="">Selecione</option>${options(activeProducts,p=>p.name+' · '+p.variant)}</select></label>
   ${field('Quantidade de reposição','quantity_'+line,'number','min="1" max="10000" value="1"')}
   <button type="button" class="secondary">Remover</button>`;
  row.querySelector('button').onclick=()=>{if(replacementLines.children.length>1)row.remove();};
  replacementLines.append(row);
 }
 operation.onchange=()=>{
  const exchanging=operation.value==='exchanges';
  fieldset.hidden=!exchanging;
  fieldset.disabled=!exchanging;
  if(exchanging&&!replacementLines.children.length)addReplacement();
 };
 $('#exchange-add').onclick=addReplacement;
}
document.querySelector('#modal-fields').addEventListener('click',e=>{const button=e.target.closest('[data-market]');if(button)marketButton(button).catch(e=>toast(e.message));});
