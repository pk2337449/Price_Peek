const $=s=>document.querySelector(s),money=n=>'₹'+n.toLocaleString('en-IN')
const icon=(d,fill='none')=>'<svg viewBox="0 0 24 24" fill="'+fill+'" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="'+d+'"/></svg>'
const heart='M12 21 3 12C-3 4 7-1 12 6 17-1 27 4 21 12Z'
$('.brand i').innerHTML=icon('M3 3H13L22 12 12 22 3 13Z M8 8h.1')
$('form i').innerHTML=icon('M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0M15 15l6 6')

function esc(value){
  return String(value).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;')
}
let items=[]
const input=$('input')
const suggestions=[
 [101,'Apple AirPods Max Silver'],[88,'Nike Air Jordan 1 Red Black'],
 [123,'Apple iPhone 13 Pro 128GB'],[78,'Apple MacBook Pro 14 inch'],
 [159,'Apple iPad mini 2021'],[90,'Puma Future Rider'],
 [103,'Apple HomePod mini'],[160,'Samsung Galaxy Tab S8 Plus']
]
let admin=false, signedIn=false, pendingQuery='', savedKey='', savedQueries=[]
function requireLogin(query){
  signedIn=false
  $('#priceNotice').hidden=true
  pendingQuery=query
  leaveLive()
  if(liveDialog.open)liveDialog.close()
  $('#account').textContent='Log in'
  $('#signup').hidden=false
  $('#saved').hidden=true
  $('#profile').hidden=true
  $('#credentials').hidden=false
  $('#loginReason').hidden=!query
  mode(false)
  if(!$('#panel').open)$('#panel').showModal()
  $('#credentials').elements.email.focus()
}
let showingSaved=false
function savedLabel(){
  $('#saved').innerHTML=icon(heart,showingSaved?'currentColor':'none')+' Saved ('+savedQueries.length+')'
  $('#saveQuery').textContent=savedQueries.includes(input.value.trim())?'Remove saved search':'Save search'
}
function browse(saved=false){
  showingSaved=saved
  $('#browseTitle').textContent=saved?'Saved searches':'Try a live search'
  $('#home').hidden=!saved
  $('#browseHelp').textContent=saved&&!savedQueries.length?'Save a search from the live results to find it here.':'Choose a product to fetch current store prices.'
  const rows=saved?savedQueries.map(q=>[null,q]):suggestions
  $('#grid').replaceChildren()
  for(const [id,q] of rows){
    const card=document.createElement('article')
    card.innerHTML=(id?'<img src="photos/'+id+'.webp" alt="">':'')+'<h3>'+esc(q)+'</h3><button>Compare live prices →</button>'
    card.querySelector('button').onclick=()=>openLive(q)
    $('#grid').append(card)
  }
  savedLabel()
}
function resetAll(){
  leaveLive()
  input.value=''
  browse()
}
$('#home').onclick=resetAll
$('#saved').onclick=()=>{leaveLive();input.value='';browse(!showingSaved)}
$('#saveQuery').onclick=()=>{
  const q=input.value.trim()
  if(!q)return
  savedQueries=savedQueries.includes(q)?savedQueries.filter(x=>x!==q):[q,...savedQueries]
  localStorage.setItem(savedKey,JSON.stringify(savedQueries))
  savedLabel()
}
input.oninput=()=>{
  leaveLive()
  if(showingSaved)browse()
  if(input.value.trim()){
    $('#browseTitle').textContent='Ready to compare'
    $('#browseHelp').textContent='Press Enter or Search live to check stores for “'+input.value.trim()+'”.'
    $('#grid').replaceChildren()
  }else browse()
}
$('form').onsubmit=e=>{e.preventDefault();searchLive()}
function readSaved(key,type='string'){
  try{
    const values=JSON.parse(localStorage.getItem(key)||'[]')
    return Array.isArray(values)?values.filter(value=>typeof value===type):[]
  }catch{return []}
}
async function loadCatalog(){
  const legacy=readSaved('peek','number')
  const response=await fetch('/api/products')
  if(!response.ok)return
  items=await response.json()
  if(legacy.length){
    savedQueries=[...new Set([...savedQueries,...items.filter(p=>legacy.includes(p.id)).map(p=>p.name)])]
    localStorage.setItem(savedKey,JSON.stringify(savedQueries))
    localStorage.removeItem('peek')
    savedLabel()
  }
}
browse()
let registering=false
const notice=message=>$('#notice').textContent=message
function mode(create){
  clearRecovery()
  $('#forgot').hidden=create
  registering=create
  notice('')
  $('#heading').textContent=$('#submitAccount').textContent=create?'Create account':'Log in'
  $('#switchMode').textContent=create?'Already registered? Log in':'Create account'
  $('#credentials').elements.password.autocomplete=create?'new-password':'current-password'
}
const passwordField=$('#credentials').elements.password
$('#reveal').onchange=()=>passwordField.type=$('#reveal').checked?'text':'password'
$('#credentials').onreset=()=>passwordField.type='password'
$('#panel').onclose=()=>{
  if($('#panel').open)return
  clearRecovery()
  pendingQuery=''
  $('#loginReason').hidden=true
  $('#credentials').reset()
}
$('#switchMode').onclick=()=>mode(!registering)
async function send(path,data,method='POST'){
  const response=await fetch('/api/'+path,{
    method,headers:{'Content-Type':'application/json','X-PricePeek':'1'},body:JSON.stringify(data)
  })
  if(!response.ok)throw Error(({401:'Incorrect Gmail address or password.',409:'This address is already registered. Choose Log in.',403:'Please log in as an administrator.'})[response.status]||'Check your entries and try again.')
}
function fillPrice(){
  const item=items.find(p=>p.id===Number($('#product').value))
  $('#price').value=item.offers.find(o=>o.store===$('#store').value).price
  notice('')
}
function fillStores(){
  const item=items.find(p=>p.id===Number($('#product').value))
  $('#store').replaceChildren(...item.offers.map(o=>new Option(o.store,o.store)))
  fillPrice()
}
$('#product').onchange=fillStores
$('#store').onchange=fillPrice
async function refreshAccount(){
  const user=await (await fetch('/api/me',{cache:'no-store'})).json()
  admin=!!user.admin
  signedIn=!!user.email
  if(signedIn && typeof tracking!=='undefined')tracking.refresh()
  $('#signup').hidden=signedIn
  $('#saved').hidden=!signedIn
  savedKey=signedIn?'liveSearches:'+user.email:''
  savedQueries=signedIn?readSaved(savedKey):[]
  if(signedIn && localStorage.liveSearches){
    savedQueries=[...new Set([...savedQueries,...readSaved('liveSearches')])]
    localStorage.setItem(savedKey,JSON.stringify(savedQueries))
    localStorage.removeItem('liveSearches')
  }
  savedLabel()
  if(signedIn&&localStorage.peek&&readSaved('peek','number').length)await loadCatalog()
  mode(false)
  $('#account').textContent=user.admin?'Admin':user.email?'Account':'Log in'
  $('#credentials').hidden=!!user.email
  $('#profile').hidden=!admin
  $('#dashboard').hidden=!user.admin
  if(user.admin&&!items.length)await loadCatalog()
  $('#editor').hidden=!user.admin||!items.length
  if(admin){
    $('#heading').textContent='Admin dashboard'
    if(items.length){
      $('#product').replaceChildren(...items.map(p=>new Option(p.name,p.id)))
      fillStores()
    }
  }
}
$('#signup').onclick=()=>{
  requireLogin('')
  mode(true)
}
$('#account').onclick=async()=>{
  await accountReady
  if(signedIn&&!admin){
    location.assign('/account/index.html')
    return
  }
  $('#panel').showModal()
  try{await refreshAccount()}catch{notice('Unable to load account.')}
}
$('#credentials').onsubmit=async event=>{
  event.preventDefault()
  const data=Object.fromEntries(new FormData(event.target))
  if(!/^[a-z0-9]+(?:[.][a-z0-9]+)*@gmail[.]com$/i.test(data.email.trim())){
    notice('Enter a Gmail address ending in @gmail.com.')
    return
  }
  try{
    if(registering)await send('register',data)
    await send('login',data)
    event.target.reset()
    await refreshAccount()
    if(signedIn){
      const query=pendingQuery
      pendingQuery=''
      $('#panel').close()
      if(query)openLive(query)
      else resetAll()
    }
   }catch(error){
    if(data.password!==data.password.trim())notice('Check for extra spaces at the start or end of your password.')
    else if(data.password.startsWith('Password: '))notice('Check whether you copied the Password: label too.')
    else notice(error.message)
  }
}
$('#logout').onclick=async()=>{
  try{await send('logout',{});location.replace('/')}
  catch(error){notice(error.message)}
}
$('#editor').onsubmit=async event=>{
  event.preventDefault()
  try{
    await send('offers',{productId:Number($('#product').value),store:$('#store').value,price:Number($('#price').value)},'PUT')
    await loadCatalog()
    notice('Price saved.')
  }catch(error){notice(error.message)}
}
const recovery=$('#recovery')
const resetHelp=$('#resetHelp').textContent
let recoveryVersion=0
function clearRecovery(){
  recoveryVersion++
  recovery.hidden=true
  recovery.reset()
  recovery.elements.email.readOnly=false
  $('#resetFields').hidden=true
  for(const field of recovery.querySelectorAll('#resetFields input'))field.disabled=true
  $('#resetHelp').textContent=resetHelp
  $('#resetSubmit').textContent='Send code'
  $('#resend').hidden=true
  $('#resend').disabled=$('#resetSubmit').disabled=false
}
$('#forgot').onclick=()=>{
  clearRecovery()
  notice('')
  const email=$('#credentials').elements.email.value
  $('#credentials').reset()
  $('#credentials').hidden=true
  $('#loginReason').hidden=true
  $('#heading').textContent='Reset password'
  recovery.hidden=false
  recovery.elements.email.value=email
  recovery.elements.email.focus()
}
function backToLogin(){
  const email=recovery.elements.email.value
  mode(false)
  $('#credentials').hidden=false
  $('#credentials').elements.email.value=email
  $('#loginReason').hidden=!pendingQuery
  passwordField.focus()
}
$('#backLogin').onclick=backToLogin
async function recover(confirmCode){
  const version=recoveryVersion
  const {email,password,confirmation,code}=recovery.elements
  if(confirmCode && password.value!==confirmation.value){
    notice('The passwords do not match.')
    return
  }
  if(confirmCode && !password.value.trim()){
    notice('Choose a password containing more than spaces.')
    return
  }
  const body={email:email.value.trim()}
  if(confirmCode)Object.assign(body,{password:password.value,code:code.value})
  $('#resend').disabled=$('#resetSubmit').disabled=true
  email.readOnly=true
  notice(confirmCode?'Checking code…':'Requesting code…')
  try{
    const response=await fetch('/api/recovery/'+(confirmCode?'confirm':'request'),{
      method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)
    })
    if(version!==recoveryVersion)return
    if(!response.ok){
      if(response.status===503)notice('Password reset email is not configured. Please contact the site administrator.')
      else if(response.status===429)notice('Please wait a minute before requesting another code.')
      else if(response.status===400)notice(confirmCode?'Invalid or expired code. Check the code or request a new one.':'Enter a valid Gmail address.')
      else notice('Password reset is unavailable. Try again later.')
      return
    }
    if(confirmCode){
      backToLogin()
      notice('Password updated. Log in with your new password.')
      return
    }
    $('#resetHelp').textContent='If this account is active, check your email and spam folder. The code expires in 10 minutes. You can resend after 1 minute.'
    $('#resetSubmit').textContent='Reset password'
    $('#resetFields').hidden=$('#resend').hidden=false
    for(const field of recovery.querySelectorAll('#resetFields input'))field.disabled=false
    code.value=''
    code.focus()
    notice('')
  }catch{if(version===recoveryVersion)notice('Unable to connect. Please try again.')}
  finally{
    if(version===recoveryVersion){
      $('#resend').disabled=$('#resetSubmit').disabled=false
      email.readOnly=!$('#resetFields').hidden
    }
  }
}
recovery.onsubmit=event=>{event.preventDefault();recover(!$('#resetFields').hidden)}
$('#resend').onclick=()=>recover(false)
const accountReady=refreshAccount().catch(()=>notice('Unable to load account.'))
