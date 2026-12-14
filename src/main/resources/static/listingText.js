// Format provider labels only. Keep original identifiers for price history and matching.
const listingTerms = new Map(Object.entries({
  पैनटोन:'Pantone', पेन्टोन:'Pantone', नॉटिकल:'Nautical', नॉटीकल:'Nautical',
  ब्लू:'Blue', ब्लैक:'Black', व्हाइट:'White', ग्रीन:'Green', रेड:'Red',
  स्टोरेज:'Storage', इंच:'inch', डिस्प्ले:'Display', कैमरा:'Camera',
  बैटरी:'Battery', रैम:'RAM', डायमेंशन:'Dimension', डायमेंसिटी:'Dimensity',
  छूट:'off', ऑफ:'off'
}))

function listingText(value, fallback='Product'){
  const text=String(value??'').normalize('NFC')
    .replace(/[०-९]/gu, digit=>String(digit.charCodeAt(0)-0x966))
    .replace(/[^\p{Script=Latin}\p{Script=Common}]+/gu, term=>listingTerms.get(term)||' ')
    .replace(/\s+/g,' ').trim()
  return /[a-z]/i.test(text)||/\d+%/.test(text)?text:fallback
}
