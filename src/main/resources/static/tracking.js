// Prices cross the API in integer paise.
const tracking = (()=>{
  const rupees=value=>'₹'+(value/100).toLocaleString('en-IN',{maximumFractionDigits:2})
  const date=ms=>new Date(ms).toLocaleString('en-IN',{day:'numeric',month:'short',hour:'numeric',minute:'2-digit'})
  const el=(tag,text,cls)=>{
    const node=document.createElement(tag)
    node.textContent=text
    if(cls)node.className=cls
    return node
  }
  const byId=id=>document.getElementById(id)
  const reached=a=>a.latest.paise<=a.target
  let revision=0, detail=0
  async function request(path,body){
    const response=await fetch('/api/tracking/'+path,body?
      {method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}:{cache:'no-store'})
    if(!response.ok)throw Error('Unable to update price tracking. Please sign in and try again.')
    if(!body)return response.json()
  }
  function chart(points){
    const box=el('div','','trend')
    const values=points.map(p=>p.paise)
    const low=Math.min(...values),high=Math.max(...values)
    const stats=el('div','','metrics')
    for(const [label,value] of [['Latest',values[0]],['Previous',values[1]],['Lowest',low]]){
      const tile=el('div',label)
      tile.append(el('b',value==null?'—':rupees(value)))
      stats.append(tile)
    }
    box.append(stats)
    if(points.length===1){
      box.append(el('p','First price recorded. Check this variant again to see the trend.'))
    }else{
      const ns='http://www.w3.org/2000/svg'
      const svg=(tag,attrs)=>{
        const node=document.createElementNS(ns,tag)
        for(const [key,value] of Object.entries(attrs))node.setAttribute(key,value)
        return node
      }
      const plot=svg('svg',{viewBox:'0 0 480 104',role:'img','aria-label':'Lowest estimated totals by check, oldest first'})
      const data=points.slice().reverse().map((p,i)=>({
        x:8+i*464/(points.length-1),y:high===low?52:94-(p.paise-low)*84/(high-low),p
      }))
      plot.append(svg('polyline',{points:data.map(d=>d.x+','+d.y).join(' '),stroke:'#007565',fill:'none','stroke-width':3}))
      for(const {x,y,p} of data){
        const dot=svg('circle',{cx:x,cy:y,r:4,fill:'#00584f'})
        const title=svg('title',{})
        title.textContent=date(p.checked)+' · '+p.store+' · '+rupees(p.paise)
        dot.append(title)
        plot.append(dot)
      }
      const dates=el('div','','trendDates')
      dates.append(el('small',date(points.at(-1).checked)),el('small',date(points[0].checked)))
      box.append(plot,dates)
    }
    const log=el('details','')
    log.append(el('summary','View '+points.length+(points.length===1?' price check':' price checks')))
    for(const p of points)log.append(el('p',date(p.checked)+' · '+p.store+' · '+rupees(p.paise)))
    box.append(log)
    return box
  }
  function editor(model,variant,alert,after){
    const form=el('form','','targetForm')
    const label=el('label','Target price (₹)')
    const input=el('input','')
    Object.assign(input,{type:'number',step:'0.01',min:'0.01',max:'999999999.99',required:true,placeholder:'Enter target'})
    if(alert)input.value=alert.target/100
    label.append(input)
    const save=el('button',alert?'Update alert':'Set alert','primary')
    const message=el('output','')
    form.append(label,save)
    async function change(target){
      for(const b of form.querySelectorAll('button'))b.disabled=true
      try{
        await request('alerts',{model,variant,target})
        await after(target===null?'Alert removed.':'Alert saved.')
      }catch(error){message.textContent=error.message}
      finally{for(const b of form.querySelectorAll('button'))b.disabled=false}
    }
    form.onsubmit=e=>{e.preventDefault();change(Math.round(Number(input.value)*100))}
    if(alert){
      const remove=el('button','Remove')
      remove.type='button'
      remove.onclick=()=>change(null)
      form.append(remove)
    }
    form.append(message)
    return form
  }
  async function refresh(message=''){
    const current=++revision
    const list=byId('alertList'),banner=byId('priceNotice')
    try{
      const alerts=await request('alerts')
      if(current!==revision)return
      const hits=alerts.filter(reached)
      if(banner){
        banner.hidden=!hits.length
        banner.textContent=hits.length===1?'Target reached for '+listingText(hits[0].model)+' · '+rupees(hits[0].latest.paise)+' at '+hits[0].latest.store+' · View alert →':hits.length+' price targets reached · View alerts →'
      }
      if(!list)return
      list.replaceChildren()
      if(message)list.append(el('output',message))
      if(!alerts.length)list.append(el('p','Open a store comparison and set a target price to track a variant.'))
      for(const a of alerts){
        const row=el('div','','alertRow')
        row.append(el('h3',listingText(a.model)),el('small',a.variant||'Variant unspecified'),
          el('p',(reached(a)?'Target reached · ':'Last checked · ')+rupees(a.latest.paise)+' at '+a.latest.store+' · '+date(a.latest.checked),reached(a)?'hit':''),
          editor(a.model,a.variant,a,refresh))
        list.append(row)
      }
    }catch{
      if(banner)banner.hidden=true
      if(list)list.textContent='Could not load alerts. Refresh to retry.'
    }
  }
  async function show(model,variant,message=''){
    const container=byId('priceTracking')
    const current=++detail
    container.textContent='Loading price history…'
    try{
      const [points,alerts]=await Promise.all([request('history?'+new URLSearchParams({model,variant})),request('alerts')])
      if(current!==detail)return
      container.replaceChildren(el('h3','Price history'))
      if(!points.length){
        container.append(el('p','Tracking starts when an offer has a known total and does not require a stock check.'))
        return
      }
      const alert=alerts.find(a=>a.model.toLowerCase()===model.toLowerCase()&&a.variant===variant)
      container.append(chart(points),el('small','Up to 30 checks for this variant. In-app alerts update when PricePeek finds new totals during searches.'))
      if(message)container.append(el('output',message))
      if(alert&&reached(alert))container.append(el('p','Target reached at '+alert.latest.store+' · '+rupees(alert.latest.paise),'hit'))
      container.append(editor(model,variant,alert,async msg=>{
        refresh(msg)
        if(detail===current)await show(model,variant,msg)
      }))
    }catch{if(detail===current)container.textContent='Price history unavailable. Reopen this comparison to retry.'}
  }
  async function wishButton(model,variant,query){
    const bar=byId('wishBar')
    const button=el('button','Loading wishlist…')
    button.disabled=true
    const link=el('a','My wishlist →')
    link.href='/account/index.html#wishlist'
    const status=el('small','')
    status.setAttribute('role','status')
    bar.replaceChildren(button,link,status)
    try{
      const items=await request('wishlist')
      let saved=items.some(i=>i.model.toLowerCase()===model.toLowerCase()&&i.variant===variant)
      function label(){
        button.disabled=false
        button.textContent=saved?'♥ Remove from wishlist':'♡ Add to wishlist'
        button.setAttribute('aria-pressed',String(saved))
      }
      label()
      button.onclick=async()=>{
        button.disabled=true
        try{
          await request('wishlist',{model,variant,query,saved:!saved})
          saved=!saved
          status.textContent=saved?'Saved to your account.':'Removed from wishlist.'
        }catch{status.textContent='Could not update your wishlist. Try again.'}
        finally{label()}
      }
    }catch{button.textContent='Wishlist unavailable'}
  }
  async function loadWishlist(){
    const list=byId('wishList')
    try{
      const items=await request('wishlist')
      list.replaceChildren()
      if(!items.length)list.append(el('p','Open a product comparison and select Add to wishlist to save a variant here.'))
      for(const item of items){
        const row=el('div','','alertRow')
        const compare=el('button','Check live price','primary')
        compare.onclick=()=>location.assign('/#wish-'+item.id)
        const remove=el('button','Remove')
        const actions=el('div','','wishActions')
        const status=el('small','')
        status.setAttribute('role','status')
        remove.onclick=async()=>{
          remove.disabled=true
          try{
            await request('wishlist',{model:item.model,variant:item.variant,saved:false})
            await loadWishlist()
          }catch{status.textContent='Could not remove this item.';remove.disabled=false}
        }
        actions.append(compare,remove,status)
        const point=item.latest
        row.append(el('h3',listingText(item.model)),el('small',item.variant||'Variant unspecified'),
          el('p',point?'Last recorded · '+rupees(point.paise)+' at '+point.store+' · '+date(point.checked):'No estimated total recorded yet.'),actions)
        list.append(row)
      }
    }catch{list.textContent='Could not load your wishlist. Refresh to retry.'}
  }
  async function getWish(id){
    return (await request('wishlist')).find(i=>i.id===id)
  }
  return {show,refresh,wishButton,loadWishlist,getWish}
})()
