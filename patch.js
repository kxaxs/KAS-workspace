const fs = require('fs');
let content = fs.readFileSync('curr.js', 'utf8');

// 1. Fix scroll - target save button by text, scroll window to it
const oldScroll = 'onFocus:()=>{const _sm=document.querySelector(".space-y-5");_sm&&setTimeout(()=>{const _btn=_sm.querySelector("button[type=button]:not([disabled])");if(_btn)_btn.scrollIntoView({block:"end",behavior:"smooth"});},300);}';
const newScroll = 'onFocus:()=>{setTimeout(()=>{const _btns=[...document.querySelectorAll("button")].filter(b=>b.textContent.includes("Создать")||b.textContent.includes("Обновить"));_btns.forEach(b=>{if(b.offsetParent!==null){const r=b.getBoundingClientRect();window.scrollTo({top:window.scrollY+r.top+r.height-16,behavior:"instant"});}});},400);}';

let count = 0;
while (content.includes(oldScroll)) {
    content = content.replace(oldScroll, newScroll, 1);
    count++;
}
console.log('Fixed scroll handlers:', count);

// 2. Fix client name clearing - only clear if value looks like manual input (not just letters)
const oldClientClear = 'onChange:Gs,onPointerDown:()=>{if(Ts.current){Ts.current.select();}},onFocus:e=>{setTimeout(()=>{if(e.target.value&&!e.target.value.trim().match(/^[a-zA-Zа-яА-ЯёЁ\\s]+$/)){e.target.value="";Ae(s=>({...s,clientName:""}));}},100);},onBlur:()=>st(!1)';

const newClientClear = 'onChange:Gs,onFocus:e=>{const v=e.target.value.trim();const isLikelyAuto=v.length>1&&/^[a-zA-Zа-яА-ЯёЁ\\s]+$/.test(v)&&v.split(" ").length<=4;if(v&&!isLikelyAuto){e.target.value="";Ae(s=>({...s,clientName:""}));}},onBlur:()=>st(!1)';

if (content.includes(oldClientClear)) {
    content = content.replace(oldClientClear, newClientClear, 1);
    console.log('Fixed client name clearing');
} else {
    // Try to find and replace the original pattern
    const altOld = 'onChange:Gs,onFocus:e=>{e.target.value&&(e.target.value="",Ae(s=>({...s,clientName:""})))},onBlur:()=>st(!1)';
    if (content.includes(altOld)) {
        content = content.replace(altOld, newClientClear, 1);
        console.log('Fixed client name (via alt pattern)');
    } else {
        console.log('Client pattern NOT FOUND');
        // Show what we have
        const idx = content.find('onChange:Gs');
        if (idx !== -1) {
            console.log('onChange:Gs at', idx, ':', content.substring(idx, idx + 200));
        }
    }
}

fs.writeFileSync('patched.js', content);
console.log('Done. Size:', content.length);