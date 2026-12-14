const $ = selector => document.querySelector(selector)
const view = $('#view'), form = $('#product'), fields = form.elements
const pages = ['Overview','Products','Platforms','Categories','Users','Price history','Analytics']
const esc = value => String(value).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;')
const money = value => '₹' + value.toLocaleString('en-IN')
let products, categories, stores, users, page = 0, selected = 0

async function request(path, body) {
  const options = {cache:'no-store'}
  if(body) {
    options.method = 'POST'
    options.headers = {'X-PricePeek':'1'}
    if(body instanceof FormData) options.body = body
    else {
      options.headers['Content-Type']='application/json'
      options.body=JSON.stringify(body)
    }
  }
  const response = await fetch('/api/'+path,options)
  if(response.status===403) {
    view.replaceChildren()
    $('dialog').close()
    $('#add').hidden=true
    $('nav').replaceChildren()
    throw Error('Admin access required. Return to the shop and log in as an administrator.')
  }
  if(!response.ok) throw Error(({
    409:'Name already used or item still in use.',
    413:'Choose a photo smaller than 3 MB.',
    400:'Check your entries and image format. Use a valid HTTPS address for stores.'
  })[response.status] || 'Could not complete the request. Refresh and try again.')
  if(!body) return response.json()
}

function statusMessage(text) { $('#status').textContent=text }
async function refresh(message='') {
  try {
    users=await request('admin/users')
    products=await request('products')
    const meta=await request('catalog')
    categories=meta.categories
    stores=meta.stores
    render()
    statusMessage(message)
  } catch(error) {statusMessage(error.message)}
}
async function change(action,body) {
  try {
    await request('admin/'+action,body)
    await refresh('Changes saved.')
  } catch(error) {statusMessage(error.message)}
}
function chart(title, rows) {
  const max=Math.max(1,...rows.map(row=>row[1]))
  return '<section><h2>'+title+'</h2>'+rows.map(([name,count])=>
    '<div class="bar">'+esc(name)+'<meter aria-label="'+esc(name)+'" max="'+max+'" value="'+count+'"></meter><b>'+count+'</b></div>').join('')+'</section>'
}
function overview(){
  const offers=products.flatMap(p=>p.offers)
  const stats=[['Products',products.length],['Offers',offers.length],['Platforms',stores.length],['Accounts',users.length]]
  view.innerHTML='<div class="stats">'+stats.map(([key,n])=>'<section>'+key+'<strong>'+n+'</strong></section>').join('')+'</div><div class="pair">'+
    chart('Products by category',categories.map(c=>[c.name,products.filter(p=>p.c===c.id).length]))+
    chart('Offers by platform',stores.map(s=>[s.name,offers.filter(o=>o.store===s.name).length]))+'</div>'
}
function button(label,action,index,style='light'){
  return '<button class="'+style+'" data-action="'+action+'" data-index="'+index+'">'+label+'</button>'
}
function productList(){
  view.innerHTML='<section><input id="search" type="search" placeholder="Find a product" aria-label="Find a product"><div id="rows"></div></section>'
  $('#search').oninput=()=>{
    const q=$('#search').value.trim().toLowerCase()
    $('#rows').innerHTML=products.map((p,i)=>p.name.toLowerCase().includes(q)?
      '<div class="line"><img alt="" src="'+(p.uploaded?'/api/pictures/'+p.id:'photos/'+p.id+'.webp')+'"><div><b>'+esc(p.name)+'</b><p>'+money(p.min)+' · '+p.offers.length+' offers</p></div>'+
      button('Edit','edit',i)+button('History','history',i)+button('Delete','delete',i,'danger')+'</div>':'').join('')||'No products found.'
  }
  $('#search').oninput()
}
function editor(p){
  form.reset()
  $('dialog h2').textContent=p?'Edit product':'Add product'
  $('dialog [role=alert]').textContent=''
  fields.id.value=p?.id||0
  fields.namedItem('name').value=p?.name||''
  fields.description.value=p?.desc||''
  fields.category.replaceChildren(...categories.map(c=>new Option(c.name,c.id)))
  fields.store.replaceChildren(...stores.map(s=>new Option(s.name,s.name)))
  fields.image.required=!p
  if(p){
    fields.category.value=p.c
    fields.store.value=p.offers[0].store
  }
  fields.store.onchange=()=>{
    const offer=p?.offers.find(o=>o.store===fields.store.value)
    fields.price.value=offer?.price||''
    $('#hint').textContent=offer?'Saving updates this store’s offer. Select another store to add or edit its price.':'Saving adds a new offer for this store.'
  }
  fields.store.onchange()
  $('dialog').showModal()
}
form.onsubmit=async event=>{
  event.preventDefault()
  const submit=form.querySelector('button')
  submit.disabled=true
  try {
    await request('admin/product',new FormData(form))
    $('dialog').close()
    page=1
    await refresh('Product saved.')
  } catch(error){
    $('dialog [role=alert]').textContent=error.message
    statusMessage(error.message)
  } finally {submit.disabled=false}
}
function settings(platform){
  const entries=platform?stores:categories
  view.innerHTML='<div class="pair"><section>'+entries.map((e,i)=>
    '<div class="line"><div><b>'+esc(e.name)+'</b><p>'+ (platform?esc(e.url):products.filter(p=>p.c===e.id).length+' products')+'</p></div>'+
    (platform?'':button('Rename','rename',i)+button('Remove','remove',i,'danger'))+'</div>').join('')+'</section>'+
    '<section><h2>Add '+(platform?'platform':'category')+'</h2><form><label>Name<input name="name" maxlength="'+(platform?40:35)+'" required></label>'+
    (platform?'<label>Search URL prefix<input name="url" type="url" required placeholder="https://shop.example/search?q="></label><p>PricePeek appends the product name. Add prices manually under Products.</p>':'<p>Only empty categories can be removed.</p>')+
    '<button>Save</button></form></section></div>'
  $('#view form').onsubmit=event=>{
    event.preventDefault()
    change(platform?'store':'category',Object.fromEntries(new FormData(event.target)))
  }
}
function userList(){
  view.innerHTML='<section><p>Suspending a shopper prevents account access. Admin accounts are protected.</p>'+users.map((u,i)=>
    '<div class="line"><div>'+esc(u.username)+'<p>'+(u.admin?'Administrator':u.paused?'Suspended':'Active shopper')+'</p></div>'+
    (u.admin?'':button(u.paused?'Restore':'Suspend','user',i,u.paused?'light':'danger'))+'</div>').join('')+'</section>'
}
function historyView(){
  view.innerHTML='<section><label>Product<select id="pick"></select></label><div id="history"></div></section>'
  const pick=$('#pick')
  pick.replaceChildren(...products.map(p=>new Option(p.name,p.id)))
  if(products.some(p=>p.id===selected)) pick.value=selected
  pick.onchange=async()=>{
    selected=Number(pick.value)
    const target=$('#history')
    if(!selected){ target.textContent='Add a product first.';return }
    const id=selected
    target.textContent='Loading…'
    try {
      const rows=await request('admin/history/'+id)
      if(id!==selected)return
      target.innerHTML=rows.map(r=>'<div class="line"><div>'+esc(r.store)+'<p>'+
        new Date(r.recorded.replace(' ','T')+'Z').toLocaleString('en-IN')+'</p></div><b>'+money(r.price)+'</b></div>').join('')
    } catch(error){statusMessage(error.message)}
  }
  pick.onchange()
}
function render(){
  $('nav').innerHTML=pages.map((label,i)=>button(label,'page',i,i===page?'active':'')).join('')
  $('h1').textContent=pages[page]
  $('#add').hidden=page>1
  ;[overview,productList,()=>settings(true),()=>settings(false),userList,historyView,analytics][page]()
}
document.addEventListener('click',event=>{
  const {action,index}=event.target.dataset
  if(!action)return
  const i=Number(index)
  statusMessage('')
  switch(action){
    case 'page': page=i;render();break
    case 'edit': editor(products[i]);break
    case 'history': selected=products[i].id;page=5;render();break
    case 'delete':
      if(confirm('Delete '+products[i].name+' and all its offers, photo and history?'))change('delete',{id:products[i].id})
      break
    case 'rename': {
      const name=prompt('Category name',categories[i].name)
      if(name)change('category',{id:categories[i].id,name})
      break
    }
    case 'remove':
      if(confirm('Remove '+categories[i].name+'?'))change('remove-category',{id:categories[i].id})
      break
    case 'user': {
      const u=users[i]
      if(confirm((u.paused?'Restore ':'Suspend ')+u.username+'?'))change('user',{name:u.username,paused:!u.paused})
    }
  }
})
$('#add').onclick=()=>editor()
$('#cancel').onclick=()=>$('dialog').close()
$('#logout').onclick=async()=>{
  try{await request('logout',{});location.replace('/')}catch(error){statusMessage(error.message)}
}
refresh()

async function analytics(){
  view.textContent='Loading analytics…'
  try{
    const data=await request('admin/analytics')
    if(page!==6)return
    const totals=data.daily.reduce((sum,r)=>sum+r.n,0)
    const stats=[['Registered accounts',data.accounts],['Searches · 30 days',totals],['Active alerts',data.alerts],['Product reviews',data.reviews]]
    view.innerHTML='<div class="stats">'+stats.map(([label,n])=>'<section>'+label+'<strong>'+n+'</strong></section>').join('')+'</div>'+
      '<section><header><h2>Search activity</h2><div class="line"><button id="days">30 days</button><button id="months">12 months</button></div></header>'+
      '<p>India time · select a bar to see its count</p><div id="activity"></div><output id="period" aria-live="polite"></output></section>'+
      '<div class="pair">'+ranking('Most searched terms',data.terms)+ranking('Lowest totals by store',data.stores)+'</div>'+
      '<p>Rankings start when analytics is enabled. A store earns one count when it ties or wins on a variant with at least two comparable stores. Searches include repeats.</p>'
    function ranking(label,list){
      return list.length?chart(label,list.map(r=>[r.label,r.n])):'<section><h2>'+label+'</h2><p>No observations yet.</p></section>'
    }
    function plot(monthly){
      const now=new Date(Date.now()+330*60000)
      const values=new Map((monthly?data.monthly:data.daily).map(r=>[r.label,r.n]))
      const max=Math.max(1,...values.values())
      const bars=$('#activity')
      bars.replaceChildren()
      $('#days').setAttribute('aria-pressed',!monthly)
      $('#months').setAttribute('aria-pressed',monthly)
      for(let i=monthly?11:29;i>=0;i--){
        const date=new Date(now)
        if(monthly){date.setUTCDate(1);date.setUTCMonth(date.getUTCMonth()-i)}
        else date.setUTCDate(date.getUTCDate()-i)
        const label=date.toISOString().slice(0,monthly?7:10)
        const n=values.get(label)||0
        const bar=document.createElement('button')
        bar.title=label+' · '+n+' searches'
        bar.setAttribute('aria-label',bar.title)
        bar.style.height=(5+95*n/max)+'%'
        bar.onfocus=bar.onmouseenter=bar.onclick=()=>{
          $('#period').textContent=bar.title
          for(const b of bars.children)b.classList.toggle('picked',b===bar)
        }
        bars.append(bar)
      }
      bars.lastChild.onclick()
    }
    $('#days').onclick=()=>plot(false)
    $('#months').onclick=()=>plot(true)
    plot(false)
  }catch(error){if(page===6)view.textContent=error.message}
}
