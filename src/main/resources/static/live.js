const liveDialog=$('#live'), cards=$('#liveCards'), liveStatus=$('#liveStatus')
const more=$('#moreLive')
let generation=0, queue=[], refreshTimer
const listings=new Map()

function leaveLive(){
  generation++
  clearTimeout(refreshTimer)
  $('#livePage').hidden=true
  $('#discovery').hidden=false
}

function openLive(query){
  input.value=query
  searchLive()
}

async function liveRequest(path,data){
  const response=await fetch('/api/live/'+path,{
    method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)
  })
  if(response.status===401){
    requireLogin(input.value.trim())
    throw Error('Please log in to compare prices.')
  }
  if(!response.ok)throw Error(({
    403:'The provider rejected the API key. Check your SerpApi configuration.',
    410:'The listing expired. Search again for current results.',
    429:'The provider request limit has been reached. Try again later.',
    503:'Live prices are not connected. Check the local SerpApi configuration.'
  })[response.status]||'Unable to retrieve live prices. Please try again.')
  return response.json()
}

let wishFilter=null
async function searchLive(wish=null,fresh=false){
  const query=input.value.trim().replace(/\bi\s*phon(?:e)?\s*(?=\d)/i,'iPhone ')
  input.value=query
  showingSaved=false
  if(!query){ input.focus();return }
  await accountReady
  if(!signedIn){requireLogin(query);return}
  leaveLive()
  const current=generation
  wishFilter=wish
  showingSaved=false
  savedLabel()
  $('#livePage').hidden=false
  $('#discovery').hidden=true
  $('#liveTitle').textContent=wish?[listingText(wish.model),wish.variant].filter(Boolean).join(' · '):'Live prices for “'+query+'”'
  liveStatus.textContent='Finding products across Indian stores…'
  cards.replaceChildren()
  listings.clear()
  checkedStores.clear()
  $('#coverage').hidden=true
  selectedVariants.clear()
  $('#moreStores').hidden=true
  $('#variantPanel').hidden=true
  $('#variantFilters').replaceChildren()
  more.hidden=true
  $('main').scrollIntoView({behavior:'smooth'})
  try {
    const choices=await liveRequest('search',{query,fresh})
    if(current!==generation)return
    queue=choices.slice()
    await loadBatch(true,fresh)
  }catch(error){if(current===generation)liveStatus.textContent=error.message}
}

function groups(data){
  const variants=new Map()
  for(const offer of data.offers){
    const variant=offer.variant||''
    if(!variants.has(variant))variants.set(variant,new Map())
    const stores=variants.get(variant)
    const id=offer.store.toLowerCase().trim()
    const current=stores.get(id)
    if(!current || orderOffers(offer,current)<0)stores.set(id,offer)
  }
  return [...variants].map(([variant,stores])=>({variant,offers:[...stores.values()].sort(orderOffers)}))
    .sort((a,b)=>(a.offers[0].total??Infinity)-(b.offers[0].total??Infinity)||b.offers.length-a.offers.length)
}

function orderOffers(a,b){
  return Number(!!a.confirmStock)-Number(!!b.confirmStock)||(a.total??Infinity)-(b.total??Infinity)||a.price-b.price
}

// Retain each listing separately so refreshing it also removes withdrawn offers.
function rebuildCards(){
  const products=new Map()
  for(const {choice,data} of listings.values()){
    const key=data.title.toLowerCase().trim()
    if(!products.has(key))products.set(key,{title:data.title,offers:[],sources:[]})
    const model=products.get(key)
    model.offers.push(...data.offers)
    model.sources.push({choice,data})
  }
  const rows=[]
  for(const model of products.values()){
    for(const group of groups(model)){
      if(wishFilter && (model.title.toLowerCase()!==wishFilter.model.toLowerCase() || group.variant!==wishFilter.variant))continue
      const sources=model.sources.filter(s=>s.data.offers.some(o=>(o.variant||'')===group.variant))
      const primary=sources.find(s=>s.data.offers.includes(group.offers[0]))
      const checked=new Date(Math.min(...sources.map(s=>Date.parse(s.data.checked)))).toISOString()
      const card=document.createElement('article')
      const data={title:model.title,checked,sources}
      renderCard(card,primary.choice,data,group)
      rows.push(card)
    }
  }
  cards.replaceChildren(...rows.sort((a,b)=>Number(a.dataset.total)-Number(b.dataset.total)))
  updateVariants()
  if(typeof tracking!=='undefined')tracking.refresh()
}

function showStoreButton(){
  renderCoverage()
  const button=$('#moreStores')
  button.hidden=![...listings.values()].some(entry=>entry.data.moreStores)
  button.disabled=false
}
$('#moreStores').onclick=async()=>{
  const current=generation
  const entry=[...listings.values()].find(e=>e.data.moreStores)
  if(!entry)return
  $('#coverage').hidden=true
  $('#moreStores').disabled=true
  more.disabled=true
  liveStatus.textContent='Checking more stores for '+listingText(entry.data.title)+'…'
  try{
    const data=await liveRequest('compare/'+entry.choice.id+'/stores/'+(entry.data.page+1),{})
    if(current!==generation)return
    const count=data.offers.length-entry.data.offers.length
    listings.set(entry.choice.id,{choice:entry.choice,data})
    rebuildCards()

    liveStatus.textContent=count>0?'Additional store listings loaded.':'No additional matching offers on this page.'
  }catch(error){if(current===generation)liveStatus.textContent=error.message}
  finally{if(current===generation){showStoreButton();more.disabled=false}}
}

async function loadBatch(initial=false,fresh=false){
  const current=generation
  more.hidden=true
  $('#coverage').hidden=true
  more.disabled=false
  $('#moreStores').hidden=true
  try{
    // Allow two extra lookups only when the initial listings produced no eligible offers.
    for(let i=0;i<4 && queue.length;i++){
      if(i>=2 && cards.querySelector('article'))break
      const choice=queue[0]
      liveStatus.textContent='Comparing store prices for '+listingText(choice.title)+'…'
      const data=await liveRequest('compare/'+choice.id,{})
      if(current!==generation)return
      queue.shift()
      listings.set(choice.id,{choice,data})
      rebuildCards()
      if(cards.querySelector('article:not([data-single])') && new Set([...cards.children].map(c=>variantFields(c.variantInfo.variant).Colour).filter(Boolean)).size>1)break
    }

    if(initial && !cards.querySelector('article:not([data-single])')){
      const pending=[...listings.values()].find(e=>e.data.moreStores)
      if(pending){
        liveStatus.textContent='Checking another page of store offers…'
        const data=await liveRequest('compare/'+pending.choice.id+'/stores/'+(pending.data.page+1),{})
        if(current!==generation)return
        listings.set(pending.choice.id,{choice:pending.choice,data})
        rebuildCards()
      }else{
        const target=stores.find(([name])=>!offersFor(name).length)
        if(target)await checkStore(target[0],current,fresh)
        if(current!==generation)return
      }
    }
    liveStatus.textContent=cards.querySelector('article')?
      'Lowest estimated totals first. Prices come from shopping listings and may vary by PIN code or offer. Confirm the final price at the store.':
      wishFilter?'No exact match for your saved variant yet. '+(queue.length?'Compare more listings to keep checking.':'Submit the search again to see other variants.'):
      queue.length?'No matching prices yet. Select Compare more listings to check the remaining results.':
      'No matching prices from selected retailers. Try the model without a colour or storage filter.'
  }catch(error){
    if(current===generation)liveStatus.textContent=error.message
  }finally{
    if(current===generation){more.hidden=!queue.length;showStoreButton();updateVariants()}
  }
}

const stores=[
    ['Amazon','https://www.amazon.in/s?k='],
    ['Flipkart','https://www.flipkart.com/search?q='],
    ['Myntra','https://www.myntra.com/'],
    ['Croma','https://www.croma.com/searchB?q='],
    ['Reliance Digital','https://www.reliancedigital.in/search?q=']
  ]
const checkedStores=new Map()
const offersFor=name=>[...listings.values()].flatMap(e=>e.data.offers).filter(o=>o.store===name)
$('#refreshPrices').onclick=()=>searchLive(wishFilter,true)

async function checkStore(store,current,fresh=false){
  liveStatus.textContent='Looking for '+store+' listings…'
  const results=await liveRequest('search',{query:input.value.trim(),store,fresh})
  if(current!==generation)return
  const choice=results.find(c=>!listings.has(c.id))
  if(choice){
    const data=await liveRequest('compare/'+choice.id,{})
    if(current!==generation)return
    queue=queue.filter(c=>c.id!==choice.id)
    listings.set(choice.id,{choice,data})
    rebuildCards()
  }
  checkedStores.set(store,choice?'No eligible offer in the listing checked':
    results.length?'Matching listings already checked':'No matching retailer listing returned')
}

function renderCoverage(){
  const rows=$('#coverageRows')
  rows.replaceChildren()
  $('#coverage').hidden=false
  for(const [name,prefix] of stores){
    const row=document.createElement('div')
    const label=document.createElement('b')
    label.textContent=name
    const status=document.createElement('span')
    const found=offersFor(name).length
    const reason=[...listings.values()].map(e=>e.data.exclusions?.[name]).find(Boolean)
    status.textContent=found?'Price found · See matching variants':reason?'Listing excluded · '+reason:
      checkedStores.get(name)||'No price in results checked so far'
    const link=document.createElement('a')
    link.href=prefix+encodeURIComponent(name==='Myntra'?input.value.split(' ').join('-'):input.value)
    link.target='_blank'
    link.rel='noopener noreferrer'
    link.textContent='Visit store ↗'
    row.append(label,status)
    if(!checkedStores.has(name)){
      const button=document.createElement('button')
      button.textContent='Check '+name
      button.onclick=async()=>{
        const current=generation
        $('#coverage').hidden=true
        more.disabled=true
        $('#moreStores').disabled=true
        try{
          await checkStore(name,current)
          if(current===generation)liveStatus.textContent=offersFor(name).length?
            name+' prices available. Check the variant below.':'No matching '+name+' price found. See store coverage for details.'
        }catch(error){if(current===generation)liveStatus.textContent=error.message}
        finally{if(current===generation){more.disabled=false;more.hidden=!queue.length;showStoreButton()}}
      }
      row.append(button)
    }
    row.append(link)
    rows.append(row)
  }
}

function storeLinks(container,query,offers){
  const missing=stores.filter(([name])=>!offers.some(o=>o.store.toLowerCase().includes(name.toLowerCase())))
  if(!missing.length)return
  const block=document.createElement('div')
  block.className='otherStores'
  block.innerHTML='<small>Explore other stores · No price for this variant yet</small>'
  for(const [name,prefix] of missing){
    const a=document.createElement('a')
    a.href=prefix+encodeURIComponent(name==='Myntra'?query.split(' ').join('-'):query)
    a.textContent=name+' ↗'
    a.target='_blank'
    a.rel='noopener noreferrer'
    block.append(a)
  }
  container.append(block)
}

function renderCard(card,choice,data,group){
  const {variant,offers}=group
  const best=offers[0]
  card.variantInfo={title:data.title,variant,best,count:offers.length}
  const known=offers.filter(o=>!o.confirmStock&&o.total!==null)
  const gap=known.length>1?Math.round((known.at(-1).total-best.total)*100)/100:0
  const label=best.confirmStock?'Confirm stock with retailer':known.length>1?'Lowest estimated total':known.length===1?'Estimated total':offers.length>1?'Lowest item price':'Item price'
  const fields=variantFields(variant)
  const labelParts=[fields.Colour||'Colour unspecified',fields.RAM&&fields.RAM+" RAM",fields.Storage,fields.Size,fields.Edition].filter(Boolean)
  const checked=new Date(data.checked).toLocaleTimeString('en-IN',{hour:'2-digit',minute:'2-digit'})
  card.toggleAttribute('data-single',offers.length===1)
  card.dataset.total=best.confirmStock?'Infinity':best.total??'Infinity'
  card.innerHTML='<div class="livePlaceholder">₹</div><div><span class="tag">Checked · '+esc(checked)+'</span>'+
    '<h3>'+esc(listingText(data.title))+'</h3><small>'+esc(labelParts.join(' · '))+'</small>'+
    '<small class="bestLabel">'+label+'</small><strong>'+money(best.total??best.price)+'</strong><small>at '+esc(best.store)+'</small></div>'+
    '<div class="prices"></div><button></button>'
  if(choice.thumbnail && (fields.Colour || !/buds|earphone/i.test(data.title))){
    const image=new Image()
    image.referrerPolicy='no-referrer'
    image.alt=listingText(data.title)
    image.onload=()=>card.querySelector('.livePlaceholder')?.replaceWith(image)
    image.src=choice.thumbnail
  }
  const prices=card.querySelector('.prices')
  prices.innerHTML='<b>'+offers.length+(offers.length===1?' store with a price':' stores compared')+'</b>'
  for(const o of offers){
    const link=document.createElement('a')
    link.href=o.link
    link.target='_blank'
    link.rel='noopener noreferrer'
    const delta=known.length>1&&known.includes(o)?Math.round((o.total-known[0].total)*100)/100:null
    if(delta===0)link.className='lowest'
    const comparison=delta===null?'':'<small>'+(delta===0?'Lowest total':money(delta)+' higher')+'</small>'
    const breakdown=o.total!=null&&o.price!==o.total
      ?'<small>Item '+money(o.price)+(o.shipping!=null?' · Delivery '+money(o.shipping):'')+'</small>':''
    link.innerHTML='<span>'+esc(o.store)+(o.confirmStock?' · Check stock':o===best?' · View deal':'')+' ↗'+breakdown+'</span><b>'+money(o.total??o.price)+(o.total===null?' · item only':'')+comparison+'</b>'
    prices.append(link)
  }
  if(gap>0)prices.insertAdjacentHTML('beforeend','<p class="savings">Save up to '+money(gap)+' compared with the highest estimated total</p>')

  const button=card.querySelector('button')
  button.textContent=offers.length===1?'View offer & price history →':'Compare '+offers.length+' stores & track price →'
  button.onclick=()=>details(card,choice,data,group)
}

function details(card,choice,data,group){
  clearTimeout(refreshTimer)
  if(!liveDialog.open)liveDialog.showModal()
  if(typeof shopperReviews!=='undefined')shopperReviews.load(data.title,group.variant)
  if(typeof tracking!=='undefined'){
    tracking.wishButton(data.title,group.variant,input.value.trim())
    tracking.show(data.title,group.variant)
  }
  const results=$('#liveResults')
  results.replaceChildren()
  $('#detailStatus').textContent=listingText(data.title)+' · '+(group.variant||'Variant unspecified')+' · Checked '+new Date(data.checked).toLocaleString('en-IN')
  for(const known of [true,false]){
    const rows=group.offers.filter(o=>(o.total!==null)===known)
    if(!rows.length)continue
    results.insertAdjacentHTML('beforeend','<h3>'+(known?'Estimated totals · lowest first':'Item prices only · total unknown')+'</h3>')
    for(const o of rows){
      const badge=o.confirmStock?' · Check stock':known&&rows.filter(r=>!r.confirmStock).length>1&&o.total===rows[0].total?' · Lowest listed total':''
      results.insertAdjacentHTML('beforeend',
        '<div class="listing"><div class="row"><b>'+esc(o.store)+badge+'</b><strong>'+money(o.total??o.price)+'</strong></div>'+
        '<p>'+esc(listingText(o.title))+'</p><p>Item '+money(o.price)+' · Delivery '+(o.shipping===null?'not listed':money(o.shipping))+
        (listingText(o.discount,'')?' · Advertised discount '+esc(listingText(o.discount)):'')+'</p>'+
        '<a target="_blank" rel="noopener noreferrer" href="'+esc(o.link)+'">View listing ↗</a></div>')
    }
  }
  storeLinks(results,data.title+' '+group.variant.replaceAll(' · ',' '),group.offers)
  const current=generation
  refreshTimer=setTimeout(async()=>{
    try{
      for(const source of data.sources){
        const next=await liveRequest('compare/'+source.choice.id,{})
        if(current!==generation||!liveDialog.open||card!==activeCard)return
        listings.set(source.choice.id,{choice:source.choice,data:next})
      }
      rebuildCards()
      showStoreButton()
      const replacement=[...cards.children].find(c=>c.variantInfo.title===data.title&&c.variantInfo.variant===group.variant)
      if(!replacement){results.replaceChildren();throw Error('This variant is no longer available. Search again.')}
      replacement.querySelector('button').click()
    }catch(error){if(liveDialog.open&&card===activeCard)$('#detailStatus').textContent=error.message}
  },Math.max(1000,Date.parse(data.checked)+301000-Date.now()))
  activeCard=card
}
let activeCard

more.onclick=()=>loadBatch()
$('#closeLive').onclick=()=>liveDialog.close()
liveDialog.onclose=()=>{clearTimeout(refreshTimer);activeCard=null}

function variantFields(variant){
  const parts=variant.split(' · ').filter(Boolean)
  const capacities=[],ram=[],sizes=[],colours=[],extras=[]
  for(const part of parts){
    if(/^\d+gb ram$/.test(part))ram.push(part.split(' ')[0].toUpperCase())
    else if(/\d(?:gb|tb)$/.test(part))capacities.push(part.toUpperCase())
    else if(/\d(?:mm|inch)$|^size |^uk |^eu |^us /.test(part))sizes.push(part.toUpperCase())
    else if(/^[45]g$/.test(part))extras.push(part.toUpperCase())
    else if(/^(pro|max|plus|ultra|mini|lite|refab|refurbished|renewed|used|pre-owned)$/.test(part))extras.push(part)
    else colours.push(part[0].toUpperCase()+part.slice(1))
  }
  return {Colour:colours.join(' / '),RAM:ram.join(" / "),Storage:capacities.join(' + '),Size:sizes.join(' / '),Edition:extras.join(' / ')}
}

const selectedVariants=new Map()
function updateVariants(){
  const panel=$('#variantPanel'),filters=$('#variantFilters')
  const entries=[...cards.querySelectorAll('article')].map(card=>({
    card,...card.variantInfo,fields:variantFields(card.variantInfo.variant)
  }))
  panel.hidden=!entries.length
  if(!entries.length)return
  const previous=new Map([...filters.querySelectorAll('select')].map(s=>[s.dataset.field,s.value]))
  filters.replaceChildren()
  const keys=Object.keys(entries[0].fields).filter(key=>key==='Colour'||entries.some(e=>e.fields[key]))
  for(const key of keys){
    const values=new Set(entries.map(e=>e.fields[key]||'Unspecified'))
    if(values.size<2)continue
    const label=document.createElement('label')
    label.textContent=key
    const select=document.createElement('select')
    select.name=key==='Storage'?'Capacity':key
    select.dataset.field=key
    select.add(new Option('All',''))
    for(const value of [...values].sort((a,b)=>a.localeCompare(b,'en',{numeric:true}))){
      select.add(new Option(value,value))
    }
    if(values.has(previous.get(key)))select.value=previous.get(key)
    select.onchange=()=>{selectedVariants.clear();applyFilters()}
    label.append(select)
    filters.append(label)
  }
  $('#clearVariants').hidden=!filters.children.length
  $('#clearVariants').onclick=()=>{
    selectedVariants.clear()
    for(const s of filters.querySelectorAll('select'))s.value=''
    applyFilters()
  }
  function applyFilters(){
    const output=$('#variantRows')
    output.replaceChildren()
    const models=new Map()
    for(const entry of entries){
      const matches=[...filters.querySelectorAll('select')].every(s=>!s.value||s.value===(entry.fields[s.dataset.field]||'Unspecified'))
      entry.card.hidden=true
      if(!matches)continue
      if(!models.has(entry.title))models.set(entry.title,new Map())
      const byVariant=models.get(entry.title)
      const old=byVariant.get(entry.variant)
      if(!old || comparePrice(entry,old)<0)byVariant.set(entry.variant,entry)
    }
    $('#variantHint').textContent=models.size?
      'Select a row to compare stores. Estimated totals include reported delivery. Item-only prices are listed separately.':
      'No matching combination. Clear filters to see available variants.'
    for(const [title,byVariant] of models){
      const heading=document.createElement('h4')
      heading.textContent=listingText(title)
      output.append(heading)
      const rows=[...byVariant.values()].sort(comparePrice)
      const selected=rows.find(e=>selectedVariants.get(title)===e.variant)||rows[0]
      selected.card.hidden=false
      const lowest=rows.find(e=>!e.best.confirmStock&&e.fields.Colour&&e.best.total!=null)?.best.total
      for(const entry of rows){
        const {best,fields,card}=entry
        const row=document.createElement('button')
        const label=keys.map(key=>fields[key]||key+' unspecified').join(' · ')||'Variant unspecified'
        const isBest=!best.confirmStock&&fields.Colour&&best.total!=null&&best.total===lowest&&rows.filter(e=>e.fields.Colour&&e.best.total!=null).length>1
        if(isBest)row.className='best'
        row.innerHTML='<span>'+esc(label)+'</span><span>'+esc(best.store)+'</span><strong>'+
          money(best.total??best.price)+'<small>'+(best.confirmStock?'Check stock':best.total==null?'Item only':isBest?'Lowest named colour':'Estimated total')+'</small></strong>'
        row.setAttribute('aria-pressed',String(entry===selected))
        row.onclick=()=>{
          selectedVariants.set(title,entry.variant)
          applyFilters()
          card.querySelector('button').click()
        }
        output.append(row)
      }
    }
  }
  function comparePrice(a,b){
    return orderOffers(a.best,b.best)
  }
  applyFilters()
}

async function openAccountSearch(){
  const match=location.hash.match(/^#(wish|recent)-([0-9]+)$/)
  if(!match)return
  history.replaceState(null,'',location.pathname)
  await accountReady
  if(!signedIn){requireLogin('');return}
  try{
    const id=Number(match[2])
    if(match[1]==='recent'){
      const response=await fetch('/api/tracking/recent',{cache:'no-store'})
      if(!response.ok)throw Error()
      const entry=(await response.json()).find(row=>row.id===id)
      if(!entry){$('#browseHelp').textContent='This search is no longer in your history.';return}
      openLive(entry.query)
      return
    }
    const wish=await tracking.getWish(id)
    if(!wish){$('#browseHelp').textContent='This item is no longer in your wishlist.';return}
    input.value=wish.query
    await searchLive(wish)
  }catch{$('#browseHelp').textContent='Unable to load this search. Please try again.'}
}
openAccountSearch()
