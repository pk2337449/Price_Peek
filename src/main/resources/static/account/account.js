const $=selector=>document.querySelector(selector)
const form=$('#personal')
const statusText=$('output')
function home(){location.replace('/')}

async function loadProfile(){
  const response=await fetch('/api/me',{cache:'no-store'})
  if(!response.ok)throw Error()
  const user=await response.json()
  if(!user.email){home();return}
  $('#email').textContent=user.email
  $('#admin').hidden=!user.admin
  for(const field of ['fullName','phone','city']){
    form.elements[field].value=user.details?.[field]||''
  }
  const name=user.details?.fullName||user.email
  $('#avatar').textContent=name.trim().split(/\s+/).slice(0,2).map(word=>word.charAt(0)).join('').toUpperCase()
  $('#loading').hidden=true
  $('section').hidden=false
  if($('#recentList'))loadRecent()
  if(typeof tracking!=='undefined')Promise.all([tracking.refresh(),tracking.loadWishlist()]).then(()=>{
    if(location.hash==='#wishlist')$('#wishlist').scrollIntoView()
    if(location.hash==='#alerts')$('#alerts').scrollIntoView()
  })
}

form.oninput=()=>statusText.textContent=''
form.onsubmit=async event=>{
  event.preventDefault()
  const data=Object.fromEntries(new FormData(form))
  if(data.phone.trim()&&!/^[+]?[0-9]{7,15}$/.test(data.phone.replace(/[ ()-]/g,''))){
    statusText.textContent='Use 7–15 digits with an optional country code.'
    return
  }
  try{
    const response=await fetch('/api/me',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)})
    if(response.status===401){home();return}
    if(!response.ok)throw Error()
    await loadProfile()
    statusText.textContent='Profile saved.'
  }catch{statusText.textContent='Unable to save. Check your details and try again.'}
}

$('#logout').onclick=async()=>{
  try{
    const response=await fetch('/api/logout',{method:'POST',headers:{'X-PricePeek':'1'}})
    if(!response.ok)throw Error()
    home()
  }catch{statusText.textContent='Unable to log out. Please retry.'}
}
let recentVersion=0
async function loadRecent(){
  const version=++recentVersion
  const list=$('#recentList'),clear=$('#clearRecent'),status=$('#recentStatus')
  clear.hidden=true
  list.replaceChildren()
  try{
    const response=await fetch('/api/tracking/recent',{cache:'no-store'})
    if(response.status===401){home();return}
    if(!response.ok)throw Error()
    const rows=await response.json()
    if(version!==recentVersion)return
    clear.hidden=rows.length===0
    if(!rows.length)list.textContent='No recent searches.'
    async function remove(id){
      if(id==null&&!confirm('Clear your recent searches? Saved searches and wishlist items will stay.'))return
      const buttons=[...$('#recent').querySelectorAll('button')]
      buttons.forEach(b=>b.disabled=true)
      status.textContent=''
      try{
        const result=await fetch('/api/tracking/recent'+(id==null?'':'/'+id),{method:'DELETE'})
        if(result.status===401){home();return}
        if(!result.ok)throw Error()
        status.textContent=id==null?'Search history cleared.':'Search removed.'
        await loadRecent()
      }catch{status.textContent='Could not remove searches. Try again.'}
      finally{buttons.forEach(b=>b.disabled=false)}
    }
    clear.onclick=()=>remove(null)
    for(const item of rows){
      const row=document.createElement('div')
      const repeat=document.createElement('a')
      repeat.href='/#recent-'+item.id
      repeat.textContent=item.query+' ↗'
      const time=document.createElement('small')
      time.textContent=new Date(item.searched).toLocaleString('en-IN',{day:'numeric',month:'short',hour:'numeric',minute:'2-digit'})
      repeat.append(time)
      const button=document.createElement('button')
      button.textContent='Delete'
      button.setAttribute('aria-label','Delete search for '+item.query)
      button.onclick=()=>remove(item.id)
      row.append(repeat,button)
      list.append(row)
    }
  }catch{if(version===recentVersion)list.textContent='Could not load recent searches. Refresh to retry.'}
}

function start(){
  loadProfile().catch(()=>$('#loading').textContent='Unable to load your account. Please refresh.')
}
window.onpagehide=()=>{$('section').hidden=true}
window.onpageshow=event=>{if(event.persisted)start()}
start()
