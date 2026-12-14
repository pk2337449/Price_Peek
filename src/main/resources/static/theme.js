// Apply the theme before the page is painted.
;(() => {
  const key='pricepeek.theme'
  const system=matchMedia('(prefers-color-scheme: dark)')
  let choice
  try {choice=localStorage.getItem(key)} catch {}
  function apply(){
    const dark=choice==='dark'||(choice!=='light'&&system.matches)
    document.documentElement.dataset.theme=dark?'dark':'light'
    const toggle=document.getElementById('themeToggle')
    if(toggle){
      toggle.setAttribute('aria-pressed',String(dark))
      toggle.title=dark?'Switch to light mode':'Switch to dark mode'
    }
  }
  apply()
  document.addEventListener('DOMContentLoaded',()=>{
    apply()
    document.getElementById('themeToggle').onclick=()=>{
      choice=document.documentElement.dataset.theme==='dark'?'light':'dark'
      apply()
      try {localStorage.setItem(key,choice)} catch {}
    }
  })
  system.addEventListener('change',apply)
  window.addEventListener('storage',event=>{
    if(event.key===key||event.key===null){choice=event.newValue;apply()}
  })
  window.addEventListener('pageshow',event=>{
    if(event.persisted){
      try {choice=localStorage.getItem(key)} catch {}
      apply()
    }
  })
})()
