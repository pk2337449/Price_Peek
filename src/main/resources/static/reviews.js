const shopperReviews=(()=>{
  const panel=document.getElementById('reviews')
  let serial=0
  async function load(model,variant,feedback=''){
    const current=++serial
    const url='/api/reviews?'+new URLSearchParams({model,variant})
    panel.textContent='Loading reviews…'
    try{
      const result=await fetch(url,{cache:'no-store'})
      if(!result.ok)throw Error()
      const {stats,rows}=await result.json()
      if(current!==serial)return
      const mine=rows.find(r=>r.mine)
      panel.innerHTML='<h3>Shopper reviews</h3><b></b><p>PricePeek community ratings for this variant. Purchases are unverified.</p>'+
        '<form><label>Rating<select required><option value="">Choose stars</option></select></label>'+
        '<label>Review (optional)<textarea maxlength="600" rows="3" placeholder="Share your experience. Leave out personal details."></textarea></label>'+
        '<button class="primary"></button><button type="button">Delete my review</button></form><output role="status"></output><div></div>'
      panel.querySelector('b').textContent=stats.n?stats.rating+' / 5 ★ · '+stats.n+' ratings':'No ratings yet'
      const form=panel.querySelector('form'),stars=form.querySelector('select'),text=form.querySelector('textarea')
      const [save,remove]=form.querySelectorAll('button')
      const output=panel.querySelector('output')
      output.textContent=feedback
      for(let i=5;i>0;i--)stars.add(new Option(i+' ★',i))
      save.textContent=mine?'Update review':'Post review'
      remove.hidden=!mine
      if(mine){stars.value=mine.stars;text.value=mine.comment}
      for(const row of rows){
        const item=document.createElement('p')
        item.textContent=(row.mine?'You':'Shopper')+' · '+row.stars+' ★ · '+new Date(row.updated).toLocaleDateString('en-IN')+'\n'+row.comment
        panel.lastElementChild.append(item)
      }
      async function change(deleting){
        save.disabled=remove.disabled=true
        try{
          const response=await fetch(deleting?url:'/api/reviews',deleting?{method:'DELETE'}:{
            method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({model,variant,stars:Number(stars.value),comment:text.value})
          })
          if(!response.ok)throw Error()
          if(serial===current)await load(model,variant,deleting?'Review removed.':'Review saved.')
        }catch{output.textContent='Unable to save changes. Please sign in and retry.'}
        finally{save.disabled=remove.disabled=false}
      }
      form.onsubmit=e=>{e.preventDefault();change(false)}
      remove.onclick=()=>{if(confirm('Delete your rating and review?'))change(true)}
    }catch{if(serial===current)panel.textContent='Reviews are unavailable. Reopen to retry.'}
  }
  return {load}
})()
