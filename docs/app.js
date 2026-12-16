'use strict';
const $=s=>document.querySelector(s), all=s=>[...document.querySelectorAll(s)];
const theme=$('#theme'),menu=$('#menu'),nav=$('#nav');
function mode(dark){
 document.documentElement.classList.toggle('dark',dark);
 document.documentElement.classList.toggle('light',!dark);
 theme.setAttribute('aria-pressed',dark);
}
const system=matchMedia('(prefers-color-scheme:dark)');
let pref;
try{pref=localStorage.getItem('theme')}catch{}
mode(pref?pref==='dark':system.matches);
system.onchange=e=>{if(!pref)mode(e.matches)};
theme.onclick=()=>{
 const dark=!document.documentElement.classList.contains('dark');
 mode(dark);pref=dark?'dark':'light';
 try{localStorage.setItem('theme',pref)}catch{}
};
function show(open){nav.classList.toggle('open',open);menu.setAttribute('aria-expanded',open)}
document.addEventListener('click',e=>{
 show(menu.contains(e.target)&&!nav.classList.contains('open'));
 if(!e.target.closest('.langs'))$('.langs').open=false;
});
document.addEventListener('keydown',e=>{
 if(e.key==='Escape'){show(false);$('.langs').open=false}
});
if($('#tools')){
 let category='';
 const input=$('input[type=search]');
 function filter(){
  let count=0;
  for(const el of all('[data-category]')){
   el.hidden=!!(category&&category!==el.dataset.category)||!(el.textContent+' '+el.dataset.key).toLowerCase().includes(input.value.trim().toLowerCase());
   if(!el.hidden)count++;
  }
  $('#empty').hidden=count>0;
 }
 input.oninput=filter;
 all('[data-filter]').forEach(b=>b.onclick=()=>{
  category=b.dataset.filter;
  all('[data-filter]').forEach(t=>t.setAttribute('aria-pressed',t===b));filter();
 });
 const tabs=all('[data-slide]'),dialog=$('dialog');
 let index=0;
 function slide(n){
  index=(n+tabs.length)%tabs.length;
  tabs.forEach((b,j)=>b.setAttribute('aria-pressed',j===index));
  for(const img of all('.gallery .phone')){
   img.src=img.src.replace(/view\d+.svg/,'view'+index+'.svg');
   img.alt='Patram · '+tabs[index].textContent;
  }
  $('#number').textContent='0'+(index+1)+' / 04';
 }
 tabs.forEach((b,j)=>b.onclick=()=>slide(j));
 $('#next').onclick=()=>slide(index+1);
 $('#prev').onclick=()=>slide(index-1);
 $('.gallery').onkeydown=e=>{
  if(e.key==='ArrowRight'||e.key==='ArrowLeft'){e.preventDefault();slide(index+(e.key==='ArrowRight'?1:-1));if(e.target.matches('[data-slide]'))tabs[index].focus()}
 };
 $('#zoom').onclick=()=>dialog.showModal();
 $('#close').onclick=()=>dialog.close();
 dialog.onclick=e=>{if(e.target===dialog)dialog.close()};
 $('#copy').onclick=async()=>{
  const node=$('#upi'),notice=$('#notice');
  let ok=false;
  try{await navigator.clipboard.writeText(node.textContent);ok=true}catch{
   const range=document.createRange(),sel=getSelection();
   range.selectNodeContents(node);sel.removeAllRanges();sel.addRange(range);
   try{ok=document.execCommand('copy')}catch{}
   if(ok)sel.removeAllRanges();
  }
  notice.textContent=ok?$('#copy').dataset.done:node.textContent;
 };
}
const repo='https://api.github.com/repos/NINAVIX/patram';
async function get(path){
 const res=await fetch(repo+path,{referrerPolicy:'no-referrer'});
 if(!res.ok)throw Error('GitHub unavailable');
 return res.json();
}
if($('#stars')){
 get('').then(r=>$('#stars').textContent=r.stargazers_count).catch(()=>{});
 get('/releases?per_page=100').then(list=>{
  const releases=list.filter(r=>!r.draft&&!r.prerelease).sort((a,b)=>Date.parse(b.published_at)-Date.parse(a.published_at));
  $('#downloads').textContent=list.flatMap(r=>r.assets).reduce((n,a)=>n+(a.name.endsWith('.apk')?a.download_count:0),0);
  for(const r of releases){
   if(!/^v\d+\.\d+\.\d+$/.test(r.tag_name))continue;
   const url='https://github.com/NINAVIX/patram/releases/download/'+r.tag_name+'/Patram-'+r.tag_name+'-release.apk';
   const asset=r.assets.find(a=>a.browser_download_url===url);
   if(!asset)continue;
   all('.apk').forEach(a=>a.href=url);
   $('[data-version]').textContent=r.tag_name;
   $('[data-size]').textContent=(asset.size/1048576).toFixed(2)+' MiB';
   $('.meta time').textContent=r.published_at.slice(0,10);
   break;
  }
 }).catch(()=>{});
}
