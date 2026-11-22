
(()=>{
'use strict';
const M=FoodModel, $=id=>document.getElementById(id);
const esc=v=>String(v??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const money=n=>'¥'+(n/100).toFixed(2), time=t=>new Date(t).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit'}), image=(file,cls='thumb')=>'<img class="'+cls+'" src="image/'+esc(file)+'" alt="" loading="lazy">';
const btn=(text,action,data={},cls='')=>'<button type="button" class="btn '+cls+'" data-action="'+action+'" '+Object.entries(data).map(([k,v])=>'data-'+k+'="'+esc(v)+'"').join(' ')+'>'+text+'</button>';
const icon=(file)=>'<img src="image/'+file+'.svg" alt="">';
let s,token='',userId=sessionStorage.getItem('campus-demo-user')||'C0001',busy=false,toastTimer,current='',orderFilter='全部',productFilter='全部',taskFilter='全部',adminFilter='全部',period='今日',query='',shopCategory='热销爆款',homeSort='评分',selectedOrder='',draft={mode:'delivery',scheduled:'',note:'',address:'addr1'},requestId=M.uid('REQ');
const user=()=>s.users.find(x=>x.id===userId)||s.users[0], shop=id=>s.shops.find(x=>x.id===id), product=id=>s.products.find(x=>x.id===id), mycart=()=>s.carts[userId]||[], quantity=id=>mycart().find(x=>x.id===id)?.qty||0;
const pairs=()=>s.orders.flatMap(o=>o.subs.map(b=>({o,b}))), mine=()=>pairs().filter(({o,b})=>o.payment&&b.shop===user().shop), mytasks=()=>s.tasks.filter(t=>t.rider===userId), active=st=>!['已完成','已送达','已取消','拒单'].includes(st);
const allowed={customer:['home','category','shop','cart','checkout','orders','detail','addresses','messages','profile'],merchant:['merchant','products','merchant-orders','stats','detail','messages','profile'],rider:['tasks','task','messages','profile'],admin:['accounts','exceptions','platform-orders','detail','logs','stats','messages','profile']};
const homeCategories=new Map([
 ['popular',['3_65','热销爆款']],
 ['rice',['3_71','炒菜盖浇饭']],
 ['noodles',['3_78','面食汤粉']],
 ['burgers',['3_88','炸鸡汉堡']],
 ['salads',['3_96','轻食沙拉']],
 ['desserts',['3_105','甜点甜品']],
 ['produce',['3_113','蔬菜水果']],
 ['all',['3_126','全部分类']]
]);
const home=()=>({customer:'home',merchant:'merchant',rider:'tasks',admin:'exceptions'})[user().role];
function toast(t){$('toast').textContent=t;$('toast').classList.add('show');clearTimeout(toastTimer);toastTimer=setTimeout(()=>$('toast').classList.remove('show'),3200)}
function setBusy(value) {
 busy=value;
 const selector=$('actor-select');
 if(selector)selector.disabled=value;
}
async function api(path, payload) {
 const options={cache:'no-store',headers:{}};
 if(token)options.headers.Authorization='Bearer '+token;
 if(payload!==undefined){
  options.method='POST';
  options.headers['Content-Type']='application/json';
  options.body=JSON.stringify(payload);
 }
 let response;
 try{response=await fetch('/api/'+path,options)}
 catch(error){throw new Error('无法连接 Java 服务，请确认服务已启动')}
 const body=await response.json();
 if(!response.ok){
  const error=new Error(body.error||'操作失败');
  error.code=body.code;
  throw error;
 }
 return body;
}
function receiveState(next) {
 next.receivedAt=Date.now();
 s=next;
}
async function switchActor(id) {
 const result=await api('session',{actor:id});
 token=result.token;
 receiveState(result.state);
 userId=result.state.userId;
 sessionStorage.setItem('campus-demo-user',userId);
 draft={mode:'delivery',scheduled:'',note:'',address:s.addresses[0]?.id||''};
 requestId=M.uid('REQ');
}
async function mutate(action,data={}) {
 try {
  const result=await api('action',{action,data});
  receiveState(result.state);
  return result.result;
 } catch(error) {
  if(error.code!=='SESSION_EXPIRED' && error.code!=='ACCOUNT_UNAVAILABLE'){
   try{receiveState(await api('state'))}catch(ignored){}
  }
  throw error;
 }
}
function navigate(route,replace=false){query='';if(replace){history.replaceState(null,'','#'+route);render()}else if(location.hash==='#'+route)render();else location.hash=route;window.scrollTo(0,0)}
const empty=(title,detail='当前没有符合条件的记录',action='')=>'<div class="empty"><strong>'+esc(title)+'</strong>'+esc(detail)+action+'</div>';
const statusPill=st=>'<span class="pill '+(['已完成','已送达','已退款'].includes(st)?'good':'')+'">'+esc(st)+'</span>';
function topbar(title,back=true,extra=''){return '<div class="topbar">'+(back?'<button class="back" data-action="back" aria-label="返回">‹</button>':'')+'<h1>'+esc(title)+'</h1>'+extra+'</div>'}
function header(title,back=true,extra=''){return '<div class="statusbar"><span>'+new Date(M.now(s)).toLocaleTimeString('zh-CN',{timeZone:'Asia/Shanghai',hour:'2-digit',minute:'2-digit'})+'</span><span class="row">'+icon('signal')+icon('wifi')+' ▰</span></div>'+topbar(title,back,extra)}
function tabs(options,value,action){return '<div class="tabs">'+options.map(x=>'<button class="'+(x===value?'active':'')+'" data-action="'+action+'" data-value="'+esc(x)+'">'+esc(x)+'</button>').join('')+'</div>'}
function search(placeholder,action='search'){return '<form class="search" data-form="'+action+'"><span style="color:var(--orange)">⌕</span><input name="query" aria-label="'+esc(placeholder)+'" placeholder="'+esc(placeholder)+'" value="'+esc(query)+'"><button>搜索</button></form>'}
function qty(p){const n=quantity(p.id);return '<div class="qty"><button data-action="qty" data-id="'+p.id+'" data-delta="-1" aria-label="减少'+esc(p.name)+'" '+(!n?'disabled':'')+'>−</button><span>'+n+'</span><button data-action="qty" data-id="'+p.id+'" data-delta="1" aria-label="添加'+esc(p.name)+'">+</button></div>'}
function totals(lines,mode='delivery'){const gs={};lines.forEach(l=>{const p=product(l.id);if(!p)return;(gs[p.shop]||(gs[p.shop]={shop:shop(p.shop),lines:[],goods:0})).lines.push(l);gs[p.shop].goods+=p.price*l.qty});return Object.values(gs).map(g=>({...g,fee:mode==='pickup'?0:g.shop.fee,discount:g.shop.threshold&&g.goods>=g.shop.threshold?Math.min(g.goods,g.shop.discount):0}));}
const sum=gs=>gs.reduce((n,g)=>n+g.goods+g.fee-g.discount,0);
function amountBox(groups){const goods=groups.reduce((n,g)=>n+g.goods,0),fee=groups.reduce((n,g)=>n+g.fee,0),discount=groups.reduce((n,g)=>n+g.discount,0);return '<div class="card money-lines"><div><span>商品金额</span><span>'+money(goods)+'</span></div><div><span>包装费</span><span>¥0.00</span></div><div><span>配送费</span><span>'+money(fee)+'</span></div><div><span>店铺优惠</span><span class="money-negative">−'+money(discount)+'</span></div><div class="divider"></div><div><strong>应付总额</strong><strong class="price">'+money(goods+fee-discount)+'</strong></div></div>'}
function cartbar(action,label,total,note){return '<div class="checkout-bar"><div class="grow"><strong class="price">'+money(total)+'</strong><div class="muted">'+esc(note)+'</div></div>'+btn(label,action)+'</div>'}
function addressCard(id,editable=true){const a=s.addresses.find(a=>a.id===id&&a.owner===userId);return '<div class="card"><div class="row between"><strong>配送至</strong>'+(editable?btn('修改','choose-address',{},'soft'):'')+'</div><div class="divider"></div>'+(a?'<h3>'+esc(a.detail)+'</h3><p class="muted">'+esc(a.name)+'　'+esc(a.phone.replace(/^(\d{3})\d{4}/,'$1****'))+'</p><p class="muted">'+esc(a.note)+'</p>':'<p class="muted">请添加收货地址</p>')+'</div>'}
function shopCards(list) {
 return list.map(x=>'<article class="shop-card" data-action="shop" data-id="'+x.id+'" role="button" tabindex="0">'+image(x.image,'thumb big')+'<div class="grow"><div class="row between"><h3>'+esc(x.name)+'</h3></div><p class="muted"><span class="rating">☆'+x.rating+'</span>　月售 '+x.sales+'+　· '+x.distance+'m</p><p class="muted">起送'+money(x.min)+'　配送'+money(x.fee)+'　'+(x.open?'营业中':'休息中')+'</p><p class="tiny danger">'+esc(x.desc)+'</p></div></article>').join('');
}
function sortShops(list) {
 return list.sort((a,b)=>homeSort==='销量'?b.sales-a.sales:b.rating-a.rating||b.sales-a.sales||a.distance-b.distance);
}
function categoryView(category) {
 const [,title]=homeCategories.get(category);
 const popularShopIds=new Set(category==='popular'
  ?s.products.filter(p=>p.listed&&p.category===title).map(p=>p.shop):[]);
 const list=s.shops.filter(sh=>category==='all'||(category==='popular'
  ?popularShopIds.has(sh.id):sh.category===title));
 return topbar(title)+'<div class="content">'+(list.length?shopCards(sortShops(list)):empty('暂无该分类商家','返回首页可查看其他分类'))+'</div>';
}
function homeView(){
 const node=$('pixso-templates').content.querySelector('[id="3_5"]').cloneNode(true);
 ['3_269','3_190','8_1'].forEach(id=>node.querySelector('[id="'+id+'"]')?.remove());
 const bind=(id,action,data={})=>{const e=node.querySelector('[id="'+id+'"]');if(e){e.dataset.action=action;for(const [k,v]of Object.entries(data))e.dataset[k]=v;e.setAttribute('role','button');e.tabIndex=0;}};
 node.querySelector('[id="3_38"]').innerHTML='<form class="home-search-form" data-form="search"><img src="image/search.svg" alt=""><input id="home-search" name="query" placeholder="搜索食堂、店铺、菜品" aria-label="搜索店铺菜品" value="'+esc(query)+'"><button type="button" id="3_44">搜索</button></form>';
 bind('3_44','home-search');bind('3_27','choose-address');bind('3_51','promo');
 for(const [value,[id]] of homeCategories)bind(id,'category',{value});
 bind('6_9','sort',{value:'全部'});bind('6_10','sort',{value:'评分'});bind('6_13','sort',{value:'销量'});node.querySelector('[id="6_14"]').textContent='销量优先';
 const a=s.addresses.find(a=>a.id===draft.address&&a.owner===userId);node.querySelector('[id="3_27"]').innerHTML='<div style="padding:5px 20px;display:flex;flex-direction:column;gap:4px"><strong style="font-size:15px">♧ '+esc(a?a.detail:'选择配送地址')+'　⌄</strong><small>预计 12–18 分钟送达宿舍楼下</small></div>';
 node.querySelector('[id="3_8"]').textContent=new Date(M.now(s)).toLocaleTimeString('zh-CN',{timeZone:'Asia/Shanghai',hour:'2-digit',minute:'2-digit'});
 const list=sortShops(s.shops.filter(x=>!query||x.name.includes(query)||s.products.some(p=>p.shop===x.id&&p.name.includes(query))));
 return '<div class="original-home">'+node.outerHTML+'</div><div class="content">'+(query?'<p class="muted">'+list.length+' 家店铺 '+btn('清除筛选','clear-home',{},'soft')+'</p>':'')+
 (list.length?shopCards(list):empty('没有找到相关店铺','试试其他关键词或分类'))+'</div>'+
 (mycart().length?cartbar('cart','购物车 · '+mycart().reduce((n,x)=>n+x.qty,0),sum(totals(mycart())),'各店铺单独配送'):'');
}
function shopView(id,returnCategory){
 const sh=shop(id);if(!sh)return empty('店铺不存在');let list=s.products.filter(p=>p.shop===id&&p.listed);
 const backRoute=homeCategories.has(returnCategory)?'category/'+returnCategory:'home';
 if(shopCategory!=='全部'&&shopCategory!=='热销爆款')list=list.filter(p=>p.category===shopCategory);
 const cats=['热销爆款','招牌盖饭','小碗配菜','靓汤饮料','套餐组合','全部'];const selected=mycart().filter(l=>product(l.id)?.shop===id),g=totals(selected);
 return '<div class="hero" style="background-image:url(image/9db6bb0a593dc59995fe5219e5d1ef2686b9a1be.png)"><div class="row between"><button class="back" data-action="go" data-route="'+backRoute+'" aria-label="返回">‹</button><div class="row"><button class="back" data-action="favorite" data-id="'+id+'" aria-label="收藏店铺">'+(s.favorites.includes(userId+':'+id)?'♥':'♡')+'</button><button class="back" data-action="shop-info" data-id="'+id+'" aria-label="店铺详情">⋯</button></div></div><span class="hero-rating">☆ '+sh.rating+'　校园热销好店</span></div><div class="shop-info"><div class="row">'+image(sh.image,'thumb')+'<div><h2>'+esc(sh.name)+'</h2><p class="muted">月售 '+sh.sales+'+ · '+esc(sh.address)+'</p>'+statusPill(sh.open?'营业中':'休息中')+'</div></div><div class="facts"><div><strong>15 分钟</strong><small>配送</small></div><div><strong>'+money(sh.min)+'</strong><small>起送</small></div><div><strong>'+money(sh.fee)+'</strong><small>配送费</small></div><div><strong>宿舍直达</strong><small>校园配送</small></div></div></div><div class="menu-layout with-bar"><aside class="menu-side">'+cats.map(c=>'<button data-action="menu-category" data-value="'+c+'" class="'+(shopCategory===c?'active':'')+'">'+c+'</button>').join('')+'</aside><div class="menu-main"><h3 style="color:var(--orange)">'+esc(shopCategory)+'</h3>'+list.map(p=>'<div class="foodrow">'+image(p.image)+'<div class="grow"><h3>'+esc(p.name)+'</h3><small>'+esc(p.desc)+'</small><div class="muted">'+(p.stock?'库存 '+p.stock:'已售罄 · 可加购预约')+'</div><div class="row between"><b class="price">'+money(p.price)+'</b>'+qty(p)+'</div></div></div>').join('')+(!list.length?empty('暂无菜品','切换其他分类看看'):'')+'</div></div>'+cartbar('cart','去结算',sum(g),'本店 '+selected.reduce((n,l)=>n+l.qty,0)+' 件 · 购物车可跨店合并');
}
function cartView(){
 const lines=mycart(),groups=totals(lines),selected=lines.filter(x=>x.selected),gs=totals(selected);
 return header('我的购物车',true,btn('管理','clear-cart',{},'secondary'))+'<div class="content with-bar">'+addressCard(draft.address)+(!lines.length?empty('购物车还是空的','去选几道喜欢的菜吧',btn('去逛逛','go',{route:'home'})):groups.map(g=>'<div class="card"><div class="row between"><h3>'+esc(g.shop.name)+'</h3>'+btn('进店','shop',{id:g.shop.id},'soft')+'</div><small>'+g.shop.rating+' 分 · 月售 '+g.shop.sales+'</small>'+g.lines.map(l=>{const p=product(l.id);return '<div class="foodrow"><input class="check" type="checkbox" aria-label="选择'+esc(p.name)+'" data-select="'+p.id+'" '+(l.selected?'checked':'')+'>'+image(p.image)+'<div class="grow"><h3>'+esc(p.name)+'</h3><small>'+esc(p.desc)+'</small><div class="row between"><b class="price">'+money(p.price)+'</b>'+qty(p)+'</div>'+(!p.listed||!p.stock?'<small class="danger">'+(!p.listed?'已下架':'普通订单库存不足')+'</small>':'')+'</div></div>'}).join('')+'</div>').join(''))+(lines.length?amountBox(gs)+'<label class="row"><input type="checkbox" class="check" data-select="all" '+(lines.every(x=>x.selected)?'checked':'')+'>全选（'+selected.reduce((n,l)=>n+l.qty,0)+' 件）</label>':'')+'</div>'+(lines.length?cartbar('checkout','去结算',sum(gs),'已选 '+selected.reduce((n,l)=>n+l.qty,0)+' 件商品'):'');
}
function checkoutView(id){
 const o=id?s.orders.find(x=>x.id===id&&x.owner===userId):null;if(id&&!o)return empty('订单不存在');
 const gs=o?o.subs.map(b=>({...b,shop:shop(b.shop),lines:b.items})):totals(mycart().filter(x=>x.selected),draft.mode);
 return header(o?'模拟支付':'确认订单',true,'<small class="green">校园保障</small>')+'<div class="content with-bar">'+(o?'<div class="notice">订单 '+esc(o.id)+' · '+esc(M.status(o))+'<br>待支付有效期 15 分钟。支付时重新检查库存，支付成功后占用库存。</div>':tabs(['配送到家','到店自取'],draft.mode==='pickup'?'到店自取':'配送到家','mode'))+
 (o?'<div class="card"><strong>'+(o.mode==='pickup'?'到店自取':esc(o.address?.detail))+'</strong><p class="muted">'+esc(o.note)+'</p></div>':(draft.mode==='delivery'?addressCard(draft.address):'<div class="notice">请到各店铺分别取餐，商家出餐后显示取餐号。</div>'))+
 (!o?'<div class="card"><label class="control-label">配送 / 取餐时间（北京时间）</label><select class="field" id="schedule-mode"><option value="now" '+(!draft.scheduled?'selected':'')+'>立即送出 / 尽快取餐</option><option value="later" '+(draft.scheduled?'selected':'')+'>预约时间</option></select>'+(draft.scheduled?'<input class="field" type="datetime-local" id="schedule-time" aria-label="预约时间" value="'+esc(draft.scheduled)+'">':'')+'<label class="control-label">订单备注</label><textarea class="field" id="order-note" placeholder="口味、放置地点等">'+esc(draft.note)+'</textarea></div>':'')+
 gs.map(g=>'<div class="card"><h3>'+esc(g.shop.name)+'</h3>'+g.lines.map(l=>{const p=o?l:product(l.id);return '<div class="foodrow">'+image(p.image)+'<div class="grow"><h3>'+esc(p.name)+'</h3><small>'+esc(p.desc)+'</small></div><div class="right"><b>'+money(p.price*l.qty)+'</b><div class="muted">×'+l.qty+'</div></div></div>'}).join('')+'</div>').join('')+amountBox(gs)+
 '<div class="card"><h3>选择支付方式</h3><label class="setting"><span>微信支付 <small>模拟</small></span><input type="radio" name="pay-method" value="微信（模拟）" checked></label><label class="setting"><span>支付宝 <small>模拟</small></span><input type="radio" name="pay-method" value="支付宝（模拟）"></label><p class="muted">不会产生真实扣款</p></div>'+
 (o&&M.status(o)==='待支付'?'<div class="actions">'+btn('模拟失败','pay-fail',{id:o.id},'secondary')+btn('取消订单','cancel',{id:o.id},'secondary')+'</div>':'')+'</div>'+
 cartbar(o?'pay':'create',o?'模拟支付 '+money(o.total):'提交订单',o?o.total:sum(gs),o?'支付成功后商家可见':'提交后生成待支付订单');
}
function orderActions(o){
 const st=M.status(o);return btn('查看详情','detail',{id:o.id},'secondary')+
 (st==='待支付'?btn('取消订单','cancel',{id:o.id},'secondary')+btn('去支付','payment',{id:o.id}):
 st==='待接单'?btn('取消订单','cancel',{id:o.id},'secondary'):
 st==='已完成'?btn('再来一单','reorder',{id:o.id},'soft'):'');
}
function ordersView(platform=false){
 const all=s.orders.filter(o=>platform||o.owner===userId),filters=['全部','待支付','待接单','制作中','待取餐','配送中','已完成','已取消','部分终止','异常','拒单'];
 const list=all.filter(o=>(orderFilter==='全部'||M.status(o)===orderFilter)&&(!query||o.id.includes(query)||o.subs.some(b=>b.shopName.includes(query))));
 return header(platform?'平台订单查询':'我的订单')+'<div class="content">'+search('搜索订单号或店铺')+tabs(filters,orderFilter,'order-filter')+'<details class="card"><summary>按时间与金额筛选</summary><form data-form="order-range"><div class="filter-grid"><label><small>开始日期</small><input class="field" type="date" name="start"></label><label><small>结束日期</small><input class="field" type="date" name="end"></label><input class="field" type="number" min="0" step=".01" name="min" placeholder="最低金额"><input class="field" type="number" min="0" step=".01" name="max" placeholder="最高金额"></div><button class="btn">筛选</button></form></details><div id="order-results">'+orderCards(list,platform)+'</div></div>';
}
function orderCards(list,platform=false){return list.length?list.map(o=>'<article class="card"><div class="order-head"><h3>'+esc(o.subs.map(b=>b.shopName).join('、'))+'</h3>'+statusPill(M.status(o))+'</div><p class="muted">'+esc(o.id)+' · '+time(o.created)+'</p><p class="muted">'+(o.mode==='pickup'?'到店自取':'配送订单')+(o.scheduled?' · 预约 '+time(o.scheduled):' · 即刻配送')+'</p><div class="divider"></div><div class="row">'+image(o.subs[0].items[0].image)+'<div class="grow">'+esc(o.subs.flatMap(b=>b.items).map(i=>i.name+' ×'+i.qty).join('、'))+'</div></div><div class="order-total"><small>'+(o.payment?'实付':'待付')+'</small><b class="price">'+money(o.total)+'</b></div><div class="actions">'+(platform?btn('查看订单','detail',{id:o.id},'secondary'):orderActions(o))+'</div></article>').join(''):empty('暂无相关订单');}
function detailsView(id){
 const o=s.orders.find(x=>x.id===id);if(!o)return empty('订单不存在');
 if(user().role==='customer'&&o.owner!==userId)return empty('无权查看此订单');
 let subs=o.subs;if(user().role==='merchant'){if(!o.payment)return empty('无权查看未支付订单');subs=subs.filter(b=>b.shop===user().shop)}
 if(!subs.length)return empty('无权查看此订单');
 const address=user().role==='customer'&&o.mode==='delivery'?'<div class="card"><h3>'+esc(o.address?.detail)+'</h3><small>'+esc(o.address?.name)+'　'+esc(o.address?.phone.replace(/^(\d{3})\d{4}/,'$1****'))+'</small><p class="muted">'+esc(o.note)+'</p><p class="muted">下单地址快照</p></div>':'';
 return header('订单详情',true,statusPill(M.status(o)))+'<div class="content">'+address+'<div class="notice">'+esc(o.id)+'<br>'+time(o.created)+' · '+(o.mode==='pickup'?'自取':'配送')+(o.scheduled?' · 预约 '+time(o.scheduled):'')+'</div>'+subs.map(b=>{
  const r=s.refunds.find(r=>r.sub===b.id);return '<div class="card"><div class="row between"><h3>'+esc(b.shopName)+'</h3>'+statusPill(b.status)+'</div><p class="muted">子订单 '+esc(b.id)+'</p>'+b.items.map(i=>'<div class="foodrow">'+image(i.image)+'<div class="grow"><h3>'+esc(i.name)+'</h3><small>'+esc(i.desc)+'</small></div><div>'+money(i.price*i.qty)+'<div class="muted">×'+i.qty+'</div></div></div>').join('')+'<div class="money-lines"><div><small>配送费 / 包装费</small><small>'+money(b.fee)+' / '+money(b.pack)+'</small></div><div><small>店铺优惠</small><small>−'+money(b.discount)+'</small></div><div><b>本店金额</b><b>'+money(b.total)+'</b></div></div>'+(b.reason?'<div class="notice">'+esc(b.reason)+'</div>':'')+
 (r?'<p class="notice">退款：'+r.status+' · '+money(r.amount)+'</p>':'')+
 (o.mode==='pickup'&&['待取餐','已取餐'].includes(b.status)?'<p>取餐号：<strong>'+esc(b.id.slice(-4).toUpperCase())+'</strong></p>':'')+
 '<details><summary class="muted">状态记录</summary><ul class="timeline">'+b.history.map(h=>'<li><strong>'+esc(h.status)+'</strong> · '+time(h.at)+'<br><small>'+esc(h.actor)+(h.reason?' · '+esc(h.reason):'')+'</small></li>').join('')+'</ul></details><div class="actions">'+
 (user().role==='customer'&&b.status==='待接单'?btn('取消本店订单','cancel',{id:o.id,sub:b.id},'secondary'):'')+
 (user().role==='customer'&&o.mode==='pickup'&&b.status==='已取餐'&&!b.dispute?btn('未成功取餐','dispute',{id:o.id,sub:b.id},'secondary'):'')+
 (user().role==='merchant'?merchantActions(o,b):'')+
 (user().role==='admin'&&o.mode==='delivery'&&['待取餐','配送中','异常'].includes(b.status)?btn('改派配送','reassign',{id:o.id,sub:b.id},'soft'):'')+'</div></div>';
 }).join('')+'<div class="card"><div class="row between"><strong>'+(user().role==='merchant'?'本店合计':'订单合计')+'</strong><strong class="price">'+money(subs.reduce((n,b)=>n+b.total,0))+'</strong></div><small>'+esc(o.payment?'支付流水：'+o.payment.id:'待支付')+'</small></div><div class="actions">'+(user().role==='customer'?orderActions(o):'')+btn('联系平台','contact',{kind:'平台'},'secondary')+'</div></div>';
}

function merchantActions(o,b){
 const d={id:o.id,sub:b.id};
 if(b.status==='待接单')return btn('拒单','reject',d,'secondary')+btn('接单','accept',d);
 if(b.status==='制作中')return btn('确认出餐','ready',d);
 if(o.mode==='pickup'&&b.status==='待取餐')return btn('顾客已取餐','pickupConfirm',d);
 return '';
}
function merchantView(){
 const list=mine(),sh=shop(user().shop),count=st=>list.filter(x=>x.b.status===st).length;
 return header(sh.name,false)+'<div class="content"><div class="notice row between"><div><strong>'+count('待接单')+' 笔订单待接单</strong><br><small>支付后请在 3 分钟内处理</small></div>'+btn('去处理','go',{route:'merchant-orders'})+'</div><div class="row between"><h2>订单概览</h2>'+btn('查看全部 ›','go',{route:'merchant-orders'},'soft')+'</div><div class="summary">'+['待接单','制作中','待取餐'].map(st=>'<button data-action="merchant-status" data-value="'+st+'"><small>'+st+'</small><strong>'+count(st)+'</strong></button>').join('')+'</div><h2>快捷管理</h2><div class="quick-grid">'+[['菜品管理','products','a94500e7166bf2607e9e3541e0b54e64472b78a2.png'],['库存管理','products','3af4c6575e92ad7a5323cdb37c59c9dc2e1c5060.png'],['预约设置','reserve-settings','04253efc4fbbce164180d6622fc2a954787edecb.png'],['经营统计','stats','69118f8069dcce332865d4f4d63f7fe7eddc1b79.png']].map(([name,route,img])=>'<button data-action="'+(route==='reserve-settings'?'reserve-settings':'go')+'" data-route="'+route+'">'+image(img,'')+name+'</button>').join('')+'</div><h2 class="section-title">店铺状态管理</h2><div class="card"><button class="setting" data-action="toggle-open"><span>营业状态</span><span class="'+(sh.open?'green':'muted')+'">'+(sh.open?'营业中':'休息中')+'　›</span></button><button class="setting" data-action="hours"><span>营业时间</span><span class="muted">'+esc(sh.hours)+'　›</span></button><button class="setting" data-action="reserve-settings"><span>预约设置</span><span class="muted">'+(sh.reserve?'已开放':'未开放')+'　›</span></button><button class="setting" data-action="discount"><span>本店优惠</span><span class="muted">'+(sh.discount?'满 '+money(sh.threshold)+' 减 '+money(sh.discount):'未设置')+'　›</span></button><button class="setting" data-action="contact" data-kind="配送员"><span>联系骑手</span><span>›</span></button></div></div>';
}
function productsView(){
 const all=s.products.filter(p=>p.shop===user().shop),list=all.filter(p=>(productFilter==='全部'||p.category===productFilter)&&(!query||p.name.includes(query)));
 return header('菜品与库存')+'<div class="content with-bar">'+search('搜索菜品')+'<div class="summary"><div><small>在售菜品</small><strong>'+all.filter(p=>p.listed&&p.stock>0).length+'</strong></div><div><small>库存售罄</small><strong>'+all.filter(p=>p.listed&&!p.stock).length+'</strong></div><div><small>已下架</small><strong>'+all.filter(p=>!p.listed).length+'</strong></div></div><h2>全部菜品</h2>'+tabs(['全部','热销爆款','招牌盖饭','小碗配菜','靓汤饮料','套餐组合'],productFilter,'product-filter')+list.map(p=>'<article class="card"><div class="row">'+image(p.image,'thumb big')+'<div class="grow"><div class="row between"><h3>'+esc(p.name)+'</h3></div><small>'+esc(p.category)+'</small><div class="row between"><b class="price">'+money(p.price)+'</b>'+statusPill(!p.listed?'已下架':p.stock?'上架中':'已售罄')+'</div><small>可用库存 '+p.stock+' · 预约日默认库存 '+p.futureStock+'</small></div></div><div class="actions">'+btn('调整库存','stock',{id:p.id},'secondary')+btn('编辑菜品','edit-product',{id:p.id},'soft')+'</div></article>').join('')+(!list.length?empty('暂无菜品'):'')+'</div><div class="checkout-bar">'+btn('+ 添加菜品','edit-product',{},'wide')+'</div>';
}
function merchantOrders(){
 let list=mine().filter(({o,b})=>(orderFilter==='全部'||b.status===orderFilter)&&(!query||b.id.includes(query)||o.id.includes(query)));
 return header('订单处理')+'<div class="content"><div class="notice">'+mine().filter(x=>x.b.status==='待接单').length+' 笔订单待接单 · 请及时处理</div>'+search('搜索订单编号')+tabs(['全部','待接单','制作中','待取餐','已取餐','已送达','已完成','拒单','已取消'],orderFilter,'order-filter')+
 list.map(({o,b})=>'<article class="card"><div class="row between"><h3>订单 #'+esc(b.id.slice(-6).toUpperCase())+'</h3>'+statusPill(b.status)+'</div><small>'+time(o.payment.at)+' 支付 · '+(o.mode==='pickup'?'自取单':'配送单')+(o.scheduled?' · 预约 '+time(o.scheduled):'')+'</small>'+
 (b.status==='待接单'?'<div class="notice" style="margin-top:10px">'+(o.scheduled?'预约订单按预约日期受理':M.now(s)-o.payment.at<180000?'接单剩余 '+Math.ceil((180000-M.now(s)+o.payment.at)/1000)+' 秒':'已超时，请尽快接单或说明原因')+'</div>':'')+
 b.items.map(i=>'<div class="foodrow">'+image(i.image)+'<div class="grow"><h3>'+esc(i.name)+' × '+i.qty+'</h3><small>'+esc(i.desc)+'</small></div></div>').join('')+'<div class="row between"><strong>合计</strong><b class="price">'+money(b.total)+'</b></div><div class="actions">'+btn('详情','detail',{id:o.id},'secondary')+merchantActions(o,b)+'</div></article>').join('')+(!list.length?empty('暂无'+(orderFilter==='全部'?'':orderFilter)+'订单'):'')+'</div>';
}
function tasksView(){
 const all=mytasks().filter(t=>t.status!=='已失效'),list=all.filter(t=>taskFilter==='全部'||(taskFilter==='可取餐'?t.status==='待取餐':t.status===taskFilter));
 return header('配送任务',false)+'<div class="content"><div class="summary">'+[['可取餐','待取餐'],['配送中','配送中'],['已完成','已完成']].map(([l,st])=>'<div><small>'+l+'</small><strong>'+all.filter(t=>t.status===st).length+'</strong></div>').join('')+'</div>'+tabs(['全部','可取餐','配送中','异常','已完成'],taskFilter,'task-filter')+list.map(t=>{
 const o=s.orders.find(o=>o.id===t.order),b=o.subs.find(b=>b.id===t.sub),sh=shop(b.shop);
 return '<article class="card" data-action="task" data-id="'+t.id+'" role="button" tabindex="0"><div class="row between"><h3>任务 #'+esc(t.id.slice(-6).toUpperCase())+'</h3>'+statusPill(t.status)+'</div><small>'+time(t.created)+' 分配 · 配送单</small><div class="route-point"><strong>接</strong>'+esc(sh.name)+'<p class="muted">'+esc(sh.address)+'</p></div><div class="route-point"><strong>送</strong>'+esc(o.address?.detail)+'</div><div class="actions">'+btn('任务详情 ›','task',{id:t.id},'soft')+'</div></article>';
 }).join('')+(!list.length?empty('暂无配送任务','商家确认出餐后会自动分配任务'):'')+'</div>';
}
function taskView(id){
 const t=s.tasks.find(t=>t.id===id&&t.rider===userId);if(!t||t.status==='已失效')return empty('任务已改派或无权访问','返回配送任务查看最新记录',btn('返回','go',{route:'tasks'}));
 const o=s.orders.find(o=>o.id===t.order),b=o.subs.find(b=>b.id===t.sub),sh=shop(b.shop);
 return header('任务详情',true,statusPill(t.status))+'<div class="content with-bar"><div class="card"><h3>配送地点</h3><div class="divider"></div><h2>'+esc(o.address?.detail)+'</h2><p class="muted">备注：'+esc(o.note||'无')+'</p><small>'+esc(o.address?.name?.slice(0,1)+'**')+'　尾号 '+esc(o.address?.phone?.slice(-4))+'</small><div class="actions">'+btn('联系顾客','contact',{kind:'顾客'},'soft')+'</div></div><div class="card"><div class="route-point"><strong>接</strong>'+esc(sh.name)+'<p class="muted">'+esc(sh.address)+'</p></div><div class="route-point"><strong>送</strong>'+esc(o.address?.detail)+'</div></div><div class="card"><h3>餐品</h3>'+b.items.map(i=>'<p>'+esc(i.name)+' × '+i.qty+'</p>').join('')+'<div class="divider"></div><div class="row between"><small>取餐号</small><strong>'+esc(b.id.slice(-4).toUpperCase())+'</strong></div><div class="row between"><small>任务分配时间</small><span>'+time(t.created)+'</span></div></div>'+
 (['待取餐','配送中'].includes(t.status)?'<div class="notice row between"><span>配送遇到问题？</span>'+btn('上报异常 ›','exception',{task:id},'soft')+'</div>':'')+
 (b.reason?'<div class="notice">'+esc(b.reason)+'</div>':'')+'</div><div class="checkout-bar">'+btn('联系商家','contact',{kind:'商家'},'secondary')+
 (t.status==='待取餐'?btn('确认已取餐','take',{task:id}):t.status==='配送中'?btn('确认已送达','deliver',{task:id}):statusPill(t.status))+'</div>';
}
function exceptionsView(){
 const refundList=s.refunds.filter(r=>r.status!=='已退款'),issues=pairs().filter(({b})=>b.status==='异常'||b.dispute||b.escalated&&b.status==='待接单'||b.stockWarning&&b.status==='待接单');
 return header('异常处理',false)+'<div class="content"><div class="summary"><div><small>待处理</small><strong>'+(refundList.length+issues.length)+'</strong></div><div><small>退款处理</small><strong>'+refundList.length+'</strong></div><div><small>订单异常</small><strong>'+issues.length+'</strong></div></div>'+tabs(['全部','待退款','订单异常','已处理'],adminFilter,'admin-filter')+
 (['全部','待退款','已处理'].includes(adminFilter)?s.refunds.filter(r=>adminFilter==='已处理'?r.status==='已退款':r.status!=='已退款').map(r=>{const o=s.orders.find(o=>o.id===r.order),b=o.subs.find(b=>b.id===r.sub);return '<div class="card"><div class="row between"><h3>退款 #'+esc(r.id.slice(-6))+'</h3>'+statusPill(r.status)+'</div><p>商家：'+esc(b.shopName)+'</p><p>金额：'+money(r.amount)+'</p><p class="muted">原因：'+esc(r.reason)+'</p><div class="actions">'+btn('查看订单','detail',{id:o.id},'secondary')+(r.status!=='已退款'?btn('核查处理','refund',{refund:r.id}):'')+'</div></div>'}).join(''):'')+
 (['全部','订单异常'].includes(adminFilter)?issues.map(({o,b})=>'<div class="card"><div class="row between"><h3>订单 #'+esc(b.id.slice(-6))+'</h3>'+statusPill(b.dispute?'自取争议':b.status)+'</div><p>商家：'+esc(b.shopName)+'</p><p class="muted">异常原因：'+esc(b.reason|| (b.stockWarning?'预约库存不足，请与顾客协商':'超时未接单，请联系顾客协调'))+'</p><div class="actions">'+btn('查看订单','detail',{id:o.id},'secondary')+(b.status==='异常'||b.dispute?btn('核查处理','resolve',{id:o.id,sub:b.id}):btn('联系商家','contact',{kind:'商家'},'soft'))+'</div></div>').join(''):'')+
 (!refundList.length&&!issues.length&&adminFilter!=='已处理'?empty('暂无待处理异常'):'')+'</div>';
}
function accountsView(){
 const list=s.users.filter(x=>(adminFilter==='全部'||adminFilter===M.roles[x.role])&&(!query||x.name.includes(query)||x.id.includes(query)));
 return header('账号与权限管理')+'<div class="content">'+search('搜索账号名称或编号')+tabs(['全部','顾客','商家','配送员'],adminFilter,'admin-filter')+list.map(x=>'<div class="card"><div class="row"><div class="profile-avatar">'+esc(x.name.slice(0,1))+'</div><div class="grow"><h3>'+esc(x.name)+'</h3><small>'+M.roles[x.role]+'账号：'+x.id+'</small><div class="row between"><small>角色：'+M.roles[x.role]+'</small>'+statusPill(x.active?'正常':'已停用')+'</div></div></div><div class="actions">'+btn('查看权限','permissions',{id:x.id},'secondary')+(x.role!=='admin'?btn('管理账号','account',{id:x.id},'soft'):'')+'</div></div>').join('')+(!list.length?empty('无匹配账号'):'')+'</div>';
}
function statsView(){
 const report=s.statistics[period];
 const total=report.revenue,refunds=report.refunds;
 const {completed,products}=report;
 return header('经营统计')+'<div class="content">'+tabs(['今日','本周','本月'],period,'period')+'<div class="stat-banner"><h3>'+period+'已完成订单营业额</h3><div class="price">'+money(total)+'</div><div class="row between"><span>已完成 '+completed+' 笔店铺订单</span><span>待完成 '+report.pending+' 笔</span></div></div><div class="card row between"><span>成功退款金额</span><strong>'+money(refunds)+'</strong></div><h2 class="section-title">菜品统计</h2>'+products.map(p=>'<div class="card row">'+image(p.image)+'<div class="grow"><h3>'+esc(p.name)+'</h3><b class="price">'+money(p.price)+'</b></div><span>销售 '+p.qty+' 份</span></div>').join('')+(!completed?empty('本时段暂无已完成订单'):'')+'<p class="muted">按店铺部分的完成时间统计；商品金额减店铺优惠，包含包装费，不含配送费。</p></div>';
}
function messagesView(){
 const list=s.messages.filter(m=>m.recipient===userId||m.recipient===user().role||m.recipient==='shop:'+user().shop);
 return header('消息通知',true,btn('全部已读','read-messages',{},'soft'))+'<div class="content">'+list.map(m=>'<div class="card"><div class="row between"><h3>'+(!m.read?'● ':'')+'订单通知</h3><small>'+time(m.at)+'</small></div><p>'+esc(m.text)+'</p>'+(m.order&&user().role!=='rider'?'<div class="actions">'+btn('查看订单','detail',{id:m.order},'soft')+'</div>':'')+'</div>').join('')+(!list.length?empty('暂无消息','接单、取消、退款和配送变化会显示在这里'):'')+'</div>';
}
function profileView(){
 const links={customer:[['收货地址','addresses'],['我的购物车','cart'],['我的订单','orders']],merchant:[['店铺工作台','merchant'],['菜品与库存','products'],['经营统计','stats']],rider:[['配送任务','tasks']],admin:[['账号与权限管理','accounts'],['异常处理','exceptions'],['平台订单查询','platform-orders'],['平台统计','stats'],['操作日志','logs']]}[user().role];
 return header('我的',false)+'<div class="content"><div class="card row"><div class="profile-avatar">'+esc(user().name.slice(0,1))+'</div><div><h2>'+esc(user().name)+'</h2><small>'+M.roles[user().role]+' · '+userId+'</small></div></div><div class="card">'+links.map(([title,route])=>'<button class="setting" data-action="go" data-route="'+route+'">'+title+'<span>›</span></button>').join('')+'</div><div class="card"><button class="setting" data-action="export">导出使用记录<span>›</span></button><button class="setting" data-action="help">使用说明<span>›</span></button>'+(user().role==='admin'?'<button class="setting" data-action="clock">演示时钟<span>›</span></button>':'')+'</div><p class="muted">课程演示 · 模拟支付<br>业务记录由 Java 服务保存到 SQLite。</p></div>';
}
function addressesView(){return header('收货地址',true,btn('+ 新增','edit-address'))+'<div class="content">'+s.addresses.filter(a=>a.owner===userId).map(a=>'<div class="card"><h3>'+esc(a.detail)+'</h3><p>'+esc(a.name)+'　'+esc(a.phone)+'</p><p class="muted">'+esc(a.note)+'</p><div class="actions">'+btn('编辑','edit-address',{id:a.id},'secondary')+btn('删除','delete-address',{id:a.id},'secondary')+btn('使用此地址','use-address',{id:a.id},'soft')+'</div></div>').join('')+'</div>'}
function logsView(){let list=s.logs.filter(l=>!query||[l.action,l.target,l.actor,l.reason].some(x=>String(x).includes(query)));return header('操作日志')+'<div class="content">'+search('搜索动作、对象、操作人')+'<div class="card">'+list.slice(0,150).map(l=>'<div class="log"><strong>'+esc(l.action)+'</strong> '+statusPill(l.result)+'<p>'+esc(l.target)+'</p><small>'+esc(l.actor)+' · '+time(l.at)+'</small><small>'+esc(l.reason)+'</small></div>').join('')+(!list.length?empty('暂无日志'):'')+'</div><small>页面展示最近 150 条，管理员可导出日志。</small></div>'}
function render(){
 if(!s)return;
 const raw=location.hash.slice(1)||home(),[route,id,returnCategory]=raw.split('/');current=raw;
 const inCategory=user().active&&user().role==='customer'&&route==='category'&&homeCategories.has(id);
 $('app').classList.toggle('category-page',inCategory);
 $('demo-bar').hidden=inCategory;
 $('bottom-nav').hidden=inCategory;
 if(!user().active){$('app').innerHTML=header('账号已停用')+empty('该演示账号已被停用','请切换管理员账号处理');renderBar();return}
 if(!allowed[user().role].includes(route)||(route==='category'&&!inCategory)){navigate(home(),true);return}
 const views={home:homeView,category:()=>categoryView(id),shop:()=>shopView(id,returnCategory),cart:cartView,checkout:()=>checkoutView(id),orders:()=>ordersView(),detail:()=>detailsView(id),merchant:merchantView,products:productsView,'merchant-orders':merchantOrders,tasks:tasksView,task:()=>taskView(id),exceptions:exceptionsView,accounts:accountsView,stats:statsView,messages:messagesView,profile:profileView,addresses:addressesView,logs:logsView,'platform-orders':()=>ordersView(true)};
 $('app').innerHTML=views[route]();const oh=$('app').querySelector('.original-home');if(oh)oh.style.zoom=$('app').clientWidth/402;renderBar();
 const orderRoute={customer:'orders',merchant:'merchant-orders',rider:'tasks',admin:'platform-orders'}[user().role];
 $('bottom-nav').innerHTML=[[home(),'首页','home'],[orderRoute,'订单','receipttext'],['messages','消息','messagecircle'],['profile','我的','userround']].map(([r,title,ic])=>'<button data-action="go" data-route="'+r+'" class="'+(route===r?'active':'')+'">'+icon(ic)+'<span>'+title+'</span></button>').join('');
}
function exportRecords(){const u=user();const clean=o=>{const {address,...rest}=M.copy(o);return rest;};if(u.role==='customer')return {role:u.role,orders:s.orders.filter(o=>o.owner===u.id),addresses:s.addresses.filter(a=>a.owner===u.id),cart:mycart()};if(u.role==='merchant')return {role:u.role,shop:shop(u.shop),products:s.products.filter(p=>p.shop===u.shop),orders:s.orders.filter(o=>o.payment&&o.subs.some(b=>b.shop===u.shop)).map(o=>{const x=clean(o);x.subs=x.subs.filter(b=>b.shop===u.shop);x.total=x.subs.reduce((n,b)=>n+b.total,0);if(x.payment)x.payment.amount=x.total;return x;})};if(u.role==='rider')return {role:u.role,tasks:mytasks().filter(t=>t.status!=='已失效').map(t=>{const a=s.orders.find(o=>o.id===t.order)?.address;return {...t,address:a?{detail:a.detail,name:a.name.slice(0,1)+'**',phoneTail:a.phone.slice(-4)}:null}})};return {role:u.role,shops:s.shops,products:s.products,users:s.users,orders:s.orders.map(clean),refunds:s.refunds,tasks:s.tasks,logs:s.logs};}
function renderBar(){
 $('demo-bar').innerHTML='<span>身份演示</span><select id="actor-select" aria-label="切换演示身份" '+(busy?'disabled':'')+'>'+s.users.map(u=>'<option value="'+u.id+'" '+(u.id===userId?'selected':'')+'>'+M.roles[u.role]+' · '+esc(u.name)+(u.active?'':'（停用）')+'</option>').join('')+'</select><button data-action="help">说明</button>';
}

let modalSubmit=null;
function modal(title,body,onSubmit=null,submit='保存'){
 modalSubmit=onSubmit;$('modal').innerHTML='<button type="button" class="close" data-action="close-modal" aria-label="关闭">×</button><h2>'+esc(title)+'</h2><form id="modal-form">'+body+(onSubmit?'<div class="actions">'+btn('取消','close-modal',{},'secondary')+'<button class="btn" type="submit">'+esc(submit)+'</button></div>':'')+'</form>';if(!$('modal').open)$('modal').showModal();
 const first=$('modal').querySelector('input,textarea,select');if(first)setTimeout(()=>first.focus(),30);
}
function confirm(title,text,fn){modal(title,'<p>'+esc(text)+'</p>',fn,'确认')}
const field=(label,name,value='',type='text',extra='')=>'<label class="control-label" for="field-'+name+'">'+esc(label)+'</label><input class="field" id="field-'+name+'" name="'+name+'" type="'+type+'" value="'+esc(value)+'" '+extra+'>';
const reasonField='<label class="control-label">处理原因</label><textarea class="field" name="reason" required placeholder="请说明原因"></textarea>';
function editAddress(id){const a=s.addresses.find(a=>a.id===id&&a.owner===userId)||{};modal(id?'编辑收货地址':'新增收货地址',field('联系人','name',a.name,'text','required maxlength="30"')+field('手机号','phone',a.phone,'tel','required pattern="1[0-9]{10}" maxlength="11"')+field('详细地址','detail',a.detail,'text','required maxlength="200"')+field('备注','note',a.note,'text','maxlength="200"'),async f=>{const id2=await mutate('address',{...f,id});draft.address=id2;toast('地址已保存')});}
function editProduct(id,stockOnly=false){
 const p=s.products.find(p=>p.id===id)||{name:'',price:0,stock:0,category:'热销爆款',desc:'',listed:true,futureStock:50};
 modal(stockOnly?'调整库存':'编辑菜品',
 (stockOnly?'<p>'+esc(p.name)+'</p>':field('菜品名称','name',p.name,'text','required maxlength="60"')+field('价格（元）','price',(p.price/100).toFixed(2),'number','min="0" max="100000" step=".01" required')+field('分类','category',p.category,'text','required')+field('菜品说明','desc',p.desc,'text','maxlength="200"'))+
 field('当前可用库存','stock',p.stock,'number','min="0" max="100000" step="1" required')+field('其他预约日期默认库存','futureStock',p.futureStock,'number','min="0" max="100000" step="1" required')+
 (!stockOnly?'<label class="setting">上架<input class="check" name="listed" type="checkbox" '+(p.listed?'checked':'')+'></label>':'')+
 '<p class="muted">可用库存不包含已占用份数。取消订单时会释放相应占用。</p>',
 async f=>{await mutate('product',{name:p.name,category:p.category,desc:p.desc,...f,id,expectedStock:id?p.stock:undefined,price:stockOnly?p.price:Math.round(Number(f.price)*100),stock:Number(f.stock),futureStock:Number(f.futureStock),listed:stockOnly?p.listed:f.listed==='on'});toast('菜品已更新')});
}
function chooseAddress(){
 const list=s.addresses.filter(x=>x.owner===userId);
 modal('选择收货地址',list.map(a=>'<button type="button" class="setting" data-action="use-address" data-id="'+a.id+'"><span><strong>'+esc(a.detail)+'</strong><br><small>'+esc(a.name)+'　'+esc(a.phone)+'</small></span><span>›</span></button>').join('')+'<div class="actions">'+btn('+ 新增地址','edit-address')+'</div>');
}
function help(){
 modal('使用说明','<p><b>普通配送：</b>顾客加购、下单、模拟支付 → 商家接单、出餐 → 配送员取餐、送达。顶部选择不同演示账号。</p><p><b>跨店退款：</b>一家店拒单后，管理员处理该店退款，其余店铺继续履约。</p><p><b>地址：</b>在「我的 → 收货地址」管理常用地址。订单创建时保存独立快照。</p><p>业务数据保存在电脑上的 SQLite。该版本使用预置账号和模拟支付。管理员可在「我的」推进演示时钟。</p><div class="actions">'+btn('知道了','close-modal')+'</div>');
}
async function clickAction(e){
 const target=e.target.closest('[data-action]');if(!target||busy)return;const a=target.dataset.action,d=target.dataset;
 if(a==='close-modal'){$('modal').close();return}
 if(a==='go'){navigate(d.route);return}
 if(a==='back'){navigate(current.startsWith('task/')?'tasks':current.startsWith('detail/')?({customer:'orders',merchant:'merchant-orders',admin:'platform-orders'}[user().role]||home()):current.startsWith('checkout')?'cart':home());return}
 if(a==='shop'){
  shopCategory='热销爆款';
  const [route,category]=current.split('/');
  navigate('shop/'+d.id+(route==='category'?'/'+category:''));
  return;
 }
 if(a==='cart'){navigate('cart');return}
 if(a==='detail'){navigate('detail/'+d.id);return}
 if(a==='task'){navigate('task/'+d.id);return}
 if(a==='help'){help();return}
 if(a==='retry'){location.reload();return}
 if(a==='contact'){modal('联系'+(d.kind||'平台'),'<p>演示虚拟号码：95000 转 8027</p><p>这是联系入口演示，不会拨打真实电话。普通商家与管理员不显示顾客真实电话或配送地址。</p><div class="actions">'+btn('关闭','close-modal')+'</div>');return}
 if(a==='home-search'){query=$('home-search').value.trim();render();return}
 if(a==='clear-home'){query='';render();return}
 if(a==='category'){navigate('category/'+d.value);return}
 if(a==='sort'){homeSort=d.value;render();return}
 if(a==='menu-category'){shopCategory=d.value;render();return}
 if(a==='order-filter'){orderFilter=d.value;render();return}
 if(a==='product-filter'){productFilter=d.value;render();return}
 if(a==='task-filter'){taskFilter=d.value;render();return}
 if(a==='admin-filter'){adminFilter=d.value;render();return}
 if(a==='period'){period=d.value;render();return}
 if(a==='merchant-status'){orderFilter=d.value;navigate('merchant-orders');return}
 if(a==='mode'){draft.mode=d.value==='到店自取'?'pickup':'delivery';render();return}
 if(a==='choose-address'){chooseAddress();return}
 if(a==='edit-address'){editAddress(d.id);return}
 if(a==='use-address'){draft.address=d.id;$('modal').close();render();toast('已选择收货地址');return}
 if(a==='delete-address'){confirm('删除地址','删除常用地址不会改变历史订单快照。',async()=>{await mutate('deleteAddress',{id:d.id});if(draft.address===d.id)draft.address=s.addresses[0]?.id||''});return}
 if(a==='clear-cart'){confirm('清空购物车','确认移除购物车中的全部菜品？',()=>mutate('clearCart'));return}
 if(a==='cancel'){confirm('取消订单','未接单部分可以取消；已支付订单取消后由管理员处理退款。',()=>mutate('cancel',{id:d.id,sub:d.sub}));return}
 if(a==='dispute'){confirm('未成功取餐','记录取餐争议并交由管理员处理。',()=>mutate('dispute',{id:d.id,sub:d.sub}));return}
 if(a==='reject'||a==='exception'){modal(a==='reject'?'拒单原因':'配送异常',reasonField,f=>mutate(a,{id:d.id,sub:d.sub,task:d.task,reason:f.reason}),'提交');return}
 if(a==='edit-product'||a==='stock'){editProduct(d.id,a==='stock');return}
 if(a==='toggle-open'){const sh=shop(user().shop);confirm('切换营业状态','确认将店铺设为'+(sh.open?'休息中':'营业中')+'？既有订单仍会继续处理。',()=>mutate('shop',{open:!sh.open}));return}
 if(a==='hours'){modal('设置营业时间',field('营业时间','hours',shop(user().shop).hours,'text','required'),f=>mutate('shop',{hours:f.hours}));return}
 if(a==='reserve-settings'){const sh=shop(user().shop);modal('预约设置','<label class="setting">允许顾客预约<input class="check" name="reserve" type="checkbox" '+(sh.reserve?'checked':'')+'></label><p class="muted">支持未来 7 天预约；各菜品的预约库存可在库存管理中调整。</p>',f=>mutate('shop',{reserve:f.reserve==='on'}));return}
 if(a==='discount'){const sh=shop(user().shop);modal('本店优惠',field('满多少元','threshold',sh.threshold/100,'number','min="0" step=".01" required')+field('减多少元','discount',sh.discount/100,'number','min="0" step=".01" required')+'<p class="muted">满额或减额设为 0 可关闭优惠。</p>',f=>mutate('shop',{threshold:Math.round(Number(f.threshold)*100),discount:Math.round(Number(f.discount)*100)}));return}
 if(a==='promo'){modal('店铺优惠','<p>此横幅保留你的原设计。优惠由各商家设置，结算时自动计算；当前没有平台首单券。</p><div class="actions">'+btn('查看附近店铺','close-modal')+'</div>');return}
 if(a==='shop-info'){const sh=shop(d.id);modal(sh.name,'<p>'+esc(sh.desc)+'</p><p>地址：'+esc(sh.address)+'</p><p>营业时间：'+esc(sh.hours)+'</p><p>预约：'+(sh.reserve?'已开放':'未开放')+'</p><p>优惠：'+(sh.discount?'满 '+money(sh.threshold)+' 减 '+money(sh.discount):'未设置')+'</p>');return}
 if(a==='permissions'){
 const u=s.users.find(x=>x.id===d.id),desc={customer:'浏览店铺、本人购物车、本人地址及订单。不能改价、改库存或执行退款。',merchant:'仅本店菜品、库存、营业状态及已支付子订单。不能查看其他店铺明细或顾客配送地址。',rider:'仅本人当前配送任务，可查看配送地址与电话尾号，不能处理已改派任务。',admin:'账号管理、退款、异常、改派及平台统计日志。干预需记录原因，不显示顾客配送地址。'};
 modal('查看权限','<p><b>'+esc(u.name)+'</b> · '+M.roles[u.role]+'</p><p>'+desc[u.role]+'</p>');return;
 }
 if(a==='account'){const u=s.users.find(x=>x.id===d.id);modal((u.active?'停用':'启用')+'账号','<p>'+esc(u.name)+' · '+u.id+'</p>'+reasonField,f=>mutate('account',{id:u.id,active:!u.active,reason:f.reason}),'确认');return}
 if(a==='refund'){
 const r=s.refunds.find(x=>x.id===d.refund);
 modal('核查退款','<p>退款金额：<b>'+money(r.amount)+'</b></p>'+reasonField+'<label class="control-label">模拟结果</label><select class="field" name="result"><option value="success">退款成功</option><option value="failure">退款失败（可重试）</option></select>',f=>mutate('refund',{refund:r.id,reason:f.reason,failure:f.result==='failure'}),'执行模拟退款');return;
 }
 if(a==='resolve'){
 const o=s.orders.find(x=>x.id===d.id),b=o.subs.find(x=>x.id===d.sub);
 const opts=b.dispute?'<option value="待取餐">恢复待取餐</option><option value="已完成">确认已完成</option>':'<option value="'+esc(b.beforeException)+'">恢复到 '+esc(b.beforeException)+'</option><option value="refund">无法履约，创建退款申请</option>';
 modal('核查异常','<p>'+esc(b.reason)+'</p><label class="control-label">处理结果</label><select class="field" name="next">'+opts+'</select>'+reasonField,f=>mutate('resolve',{id:o.id,sub:b.id,next:f.next,reason:f.reason}),'确认处理');return;
 }
 if(a==='reassign'){
 modal('改派配送','<label class="control-label">配送员</label><select class="field" name="rider">'+s.users.filter(x=>x.role==='rider'&&x.active).map(x=>'<option value="'+x.id+'">'+esc(x.name)+' · '+x.id+'</option>').join('')+'</select>'+reasonField,f=>mutate('reassign',{id:d.id,sub:d.sub,rider:f.rider,reason:f.reason}));return;
 }
 if(a==='clock'){
 modal('推进演示时钟','<p>当前演示时间：'+time(M.now(s))+'</p><label class="control-label">向前推进</label><select class="field" name="minutes">'+[1,3,5,15,30,1440].map(n=>'<option value="'+n+'">'+(n===1440?'1 天':n+' 分钟')+'</option>').join('')+'</select><p class="muted">可验证待支付 15 分钟取消、未接单提醒与自取 30 分钟完成。会影响当前所有演示订单。</p>',f=>mutate('advance',{minutes:Number(f.minutes)}),'推进');return;
 }
 if(a==='export'){const data=JSON.stringify(exportRecords(),null,2);const blob=new Blob([data],{type:'application/json'}),url=URL.createObjectURL(blob),link=document.createElement('a');link.href=url;link.download='校园点餐使用记录-'+M.date(M.now(s))+'.json';link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);toast('记录已导出');return}
 if(a==='checkout'){
  if(!mycart().some(x=>x.selected)){toast('请选择需要结算的菜品');return}
  requestId=M.uid('REQ');navigate('checkout');return;
 }
 setBusy(true);target.disabled=true;
 try{
  if(a==='qty')await mutate('cart',{id:d.id,delta:Number(d.delta)});
  else if(a==='favorite'){await mutate('favorite',{id:d.id});toast('收藏状态已更新')}
  else if(a==='payment'){navigate('checkout/'+d.id);return}
  else if(a==='create'){
   draft.note=$('order-note')?.value??draft.note;draft.scheduled=$('schedule-time')?.value??draft.scheduled;
   const lines=mycart().filter(x=>x.selected),changed=lines.filter(l=>product(l.id).price!==l.price);
   if(changed.length){const prices=Object.fromEntries(changed.map(l=>[l.id,product(l.id).price]));modal('价格已变化，请重新确认',changed.map(l=>'<p>'+esc(product(l.id).name)+'：'+money(l.price)+' → '+money(product(l.id).price)+'</p>').join(''),async()=>{await mutate('confirmPrices',{prices});toast('已确认新价格，请再次提交订单')},'接受新价格');return}
   const invalid=lines.filter(l=>!product(l.id).listed||(!draft.scheduled&&(!shop(product(l.id).shop).open||product(l.id).stock<l.qty)));
   if(invalid.length){modal('部分商品暂不可售',invalid.map(l=>'<p>'+esc(product(l.id).name)+'：'+(!product(l.id).listed?'已下架':!shop(product(l.id).shop).open?'店铺休息':'库存不足')+'</p>').join('')+'<p>可移除这些商品，重新确认其余商品金额后下单。</p>',async()=>{for(const l of invalid)await mutate('cart',{id:l.id,qty:0})},'移除不可售商品');return}
   const id=await mutate('create',{...draft,request:requestId});navigate('checkout/'+id);return;
  }
  else if(a==='pay'||a==='pay-fail'){
   const id=d.id||current.split('/')[1];assertLocal(id,'请先提交订单');
   await mutate('pay',{id,method:document.querySelector('[name="pay-method"]:checked')?.value,failure:a==='pay-fail'});
   toast(a==='pay-fail'?'已模拟支付失败，订单仍待支付':'模拟支付成功，等待商家接单');
   if(a==='pay'){navigate('detail/'+id);return}
  }
  else if(a==='reorder'){const o=s.orders.find(x=>x.id===d.id&&x.owner===userId);for(const i of o.subs.flatMap(b=>b.items))await mutate('cart',{id:i.id,delta:i.qty});navigate('cart');toast('已按当前菜品价格加入购物车');return}
  else if(['accept','ready','pickupConfirm','take','deliver'].includes(a)){await mutate(a,{id:d.id,sub:d.sub,task:d.task});toast('状态已更新')}
  else if(a==='read-messages'){await mutate('readMessages');toast('已标记为已读')}
  render();
 }catch(err){toast(err.message);render()}finally{setBusy(false);target.disabled=false}
}
const assertLocal=(v,msg)=>{if(!v)throw Error(msg)};
document.addEventListener('click',e=>{clickAction(e).catch(err=>toast(err.message))});
document.addEventListener('keydown',e=>{if(e.target.matches('[role="button"][data-action]')&&(e.key==='Enter'||e.key===' ')){e.preventDefault();e.target.click()}if(e.target.id==='home-search'&&e.key==='Enter'){query=e.target.value.trim();render()}});
document.addEventListener('change',async e=>{
 try{
  if(e.target.id==='actor-select'){
   if(busy){e.target.value=userId;return}
   setBusy(true);
   try{await switchActor(e.target.value);orderFilter='全部';adminFilter='全部';taskFilter='全部';$('modal').close();navigate(home(),true)}
   finally{setBusy(false)}
   return;
  }
  if(e.target.matches('[data-select]')){await mutate('selectCart',{id:e.target.dataset.select==='all'?undefined:e.target.dataset.select,selected:e.target.checked});render()}
  if(e.target.id==='schedule-mode'){if(e.target.value==='later'){draft.scheduled=M.campusInputTime(M.now(s)+3600000)}else draft.scheduled='';draft.note=$('order-note')?.value??draft.note;render()}
  if(e.target.id==='schedule-time')draft.scheduled=e.target.value;
  if(e.target.id==='order-note')draft.note=e.target.value;
 }catch(err){toast(err.message);render()}
});
document.addEventListener('submit',async e=>{
 e.preventDefault();const f=Object.fromEntries(new FormData(e.target));
 if(e.target.id==='modal-form'&&modalSubmit){
  if(busy)return;setBusy(true);const submit=e.target.querySelector('[type="submit"]');if(submit)submit.disabled=true;
  try{await modalSubmit(f);$('modal').close();render()}catch(err){toast(err.message)}finally{setBusy(false);if(submit)submit.disabled=false}return;
 }
 if(e.target.dataset.form==='search'){query=f.query.trim();render();return}
 if(e.target.dataset.form==='order-range'){
  if(busy)return;
  setBusy(true);
  try {
   const min=f.min===''?undefined:Math.round(Number(f.min)*100);
   const max=f.max===''?undefined:Math.round(Number(f.max)*100);
   const list=await api('order-search',{min,max,start:f.start,end:f.end,keyword:query,status:orderFilter});
   const output=$('order-results');
   if(output)output.innerHTML=orderCards(list,user().role==='admin');
  } catch(error) {
   toast(error.message);
  } finally {
   setBusy(false);
  }
 }
});
window.addEventListener('hashchange',render);
let refreshing=false;
async function refreshClock(){
 if(busy||refreshing||!s)return;
 refreshing=true;
 const currentToken=token;
 try {
  const next=await api('state');
  if(currentToken!==token || busy || next.revision<s.revision)return;
  const changed=next.revision!==s.revision;
  receiveState(next);
  const editing=document.activeElement?.matches('input, select, textarea');
  if(changed&&!editing&&!$('modal').open&&!current.startsWith('checkout'))render();
 } catch(error) {
  if(currentToken!==token)return;
  if(error.code==='SESSION_EXPIRED'||error.code==='ACCOUNT_UNAVAILABLE'){
   token='';
   await boot();
  }
 } finally {
  refreshing=false;
 }
}
async function boot(){
 try {
  const actors=await api('actors');
  const remembered=actors.find(actor=>actor.id===userId&&actor.active);
  await switchActor((remembered||actors.find(actor=>actor.active)).id);
  render();
 } catch(error) {
  $('app').innerHTML='<div class="content">'+empty('无法连接点餐服务',error.message,
     btn('重试', 'retry'))+'</div>';
 }
}
boot();
setInterval(refreshClock,5000);
})();
