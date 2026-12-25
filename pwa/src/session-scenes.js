import {mountSessionRating,ratingStars} from './session-rating.js';
import {SBSMssModules, resolveVenuePoi, createRoutePinSvg} from './mss-modules.js';

// The structure and dimensions follow session_view, session_header_view,
// session_info_view, session_questions_view and poll_view from MSS.
export function sessionScene(env) {
 const {item,main,n,b,t,api,title,action,back,toSession,isCurrent,report,notice,favoriteButton,isFavorite,avatar,people,personView,venue,language,profile}=env;
 const mss=(typeof window!=='undefined'&&window.SBSMssModules)||SBSMssModules;
 const path='/sessions/'+encodeURIComponent(item.id), card=n('div',{class:'mss-session-card'});
 const header=n('div',{class:'mss-session-heading'},n('h2',{},item.title||''));
 const tabs=n('div',{class:'mss-session-tabs',role:'tablist'}), content=n('div',{class:'mss-session-content'});
 const infoButton=b(t('Информация','Information'),()=>show('info'));
 const questionsButton=b(t('Вопросы и оценка','Q&A & Rating'),()=>show('questions'));
 for(const [index,tab] of [infoButton,questionsButton].entries()){tab.setAttribute('role','tab');tab.id='mss-session-tab-'+index;tab.setAttribute('aria-controls','mss-session-panel');tabs.append(tab);}
 const panel=n('section',{id:'mss-session-panel',role:'tabpanel'});
 content.append(panel);card.append(header,tabs,content);main.className='native-main mss-session-main';main.replaceChildren(card);
 const favorite=favoriteButton('sessions',item.id);favorite.classList.add('mss-session-favorite');
 const calendar=action('calendar',t('Добавить в календарь','Add to calendar'),downloadCalendar);
 title(t('Сессия','Session'),back,[favorite,calendar]);
 const date=()=>{if(!item.date)return '';let d=new Date(item.date+'T12:00:00');return Number.isNaN(d.getTime())?item.date:d.toLocaleDateString(language==='ru'?'ru-RU':'en-GB',{day:'numeric',month:'long',year:'numeric'});};
 function row(icon,body,click){const child=n('span',{},body);const parts=[n('img',{src:'/app/assets/native-'+icon+'.svg',alt:''}),child];if(click)parts.push(n('span',{class:'mss-row-chevron','aria-hidden':'true'},'›'));return click?b(parts,click,'mss-session-metadata'):n('div',{class:'mss-session-metadata'},...parts);}
 const resolvedPoi=(typeof window!=='undefined'&&typeof window.SBSResolveVenuePoi==='function'
  ?window.SBSResolveVenuePoi(item.room||item,item.kind||item.track_id||'session')
  :resolveVenuePoi(item.room||item,item.kind||item.track_id||'session'));
 const routeToRoom=(poiId=resolvedPoi?.poiId||item.room,label=item.title||resolvedPoi?.label||'')=>{
  if(poiId && typeof window!=='undefined' && typeof window.SBSRouteToPoi==='function'){
   Promise.resolve(window.SBSRouteToPoi(poiId,label,{kind:'session'})).catch(report);
  }else if(poiId && typeof window!=='undefined' && typeof window.SBSFocusMapPoi==='function'){
   window.SBSFocusMapPoi(poiId);
  }else{
   venue();
  }
 };
 const openRoomOnMap=()=>routeToRoom();
 const information=n('div',{class:'mss-session-information'});
 information.addEventListener('click',e=>{
  const routeBtn=e.target.closest('button[data-route-poi]');
  if(!routeBtn||!information.contains(routeBtn))return;
  e.preventDefault();
  e.stopPropagation();
  routeToRoom(routeBtn.dataset.routePoi,routeBtn.dataset.routeLabel||item.title||'');
 });
 const period=[item.start_time,item.end_time].filter(Boolean).join('–');if(item.date||period)information.append(row('clock',[date(),period].filter(Boolean).join(' · ')));
 const displayRoom=item.room||(resolvedPoi?`${resolvedPoi.label} · ${t('2 этаж','Floor 2')}`:'');
 if(displayRoom)information.append(row('pin',displayRoom,openRoomOnMap));
 if(resolvedPoi){
  const routeBar=n('div',{class:'mss-session-route-bar'});
  const renderRouteBar=()=>{
   const enrolled=typeof isFavorite==='function'?isFavorite('sessions',item.id):favorite.getAttribute('aria-pressed')==='true';
   routeBar.classList.toggle('is-enrolled',enrolled);
   const copy=n('div',{class:'mss-session-route-copy'},
    n('strong',{},enrolled?t('★ Вы записаны · Построить маршрут','★ You are enrolled · Plot route'):`${resolvedPoi.shortLabel||resolvedPoi.label} · ${t('2 этаж','Floor 2')}`),
    n('small',{},enrolled?`${resolvedPoi.label} · ${t('пешком от Входа № 1','walk from Entrance 1')}`:t('Отметить A* маршрут на карте площадки','Plot A* route on venue map')),
   );
   const pill=n('button',{type:'button',class:'mss-route-pill'+(enrolled?' mss-route-pill-primary':''),'data-route-poi':resolvedPoi.poiId,'data-route-label':item.title||resolvedPoi.label,'data-route-kind':'session'},createRoutePinSvg(),n('span',{},t('Маршрут на карте','Route on map')));
   routeBar.replaceChildren(copy,pill);
  };
  renderRouteBar();
  favorite.addEventListener('favorite-changed',renderRouteBar);
  information.append(routeBar);
 }
 if(item.track)information.append(n('div',{class:'mss-session-tag'},item.track));
 if(item.description)information.append(n('p',{class:'mss-session-description'},item.description));
 const speakerNames=(Array.isArray(item.speakers)?item.speakers:[]).map(s=>typeof s==='string'?s:s?.name).filter(Boolean);
 const normal=value=>String(value||'').trim().replace(/\s+/g,' ').toLocaleLowerCase();
 let matched=0;
 for(const name of speakerNames){const person=people.find(p=>normal(p.name)===normal(name));if(!person)continue;matched++;const copy=n('span',{},n('strong',{},person.name),n('small',{},[person.position,person.company].filter(Boolean).join(' · ')));information.append(b([avatar(person),copy],()=>personView(person),'mss-session-speaker'));}
 if(speakerNames.length>matched)information.append(n('p',{class:'mss-session-speaker-fallback'},speakerNames.filter(name=>!people.some(p=>normal(p.name)===normal(name))).join(', ')));

 // Interactive Session Q&A & 1-5 Star Rating widget via SBSMssModules
 const engageHost=n('section',{class:'mss-session-engage-host'});
 const questionPanel=n('div',{class:'mss-session-questions'});
 let engageCtrl=null;
 let engageLoaded=false;

 function cleanupEngage(){
  engageCtrl?.destroy?.();
  engageCtrl=null;
 }

 const detachObserver=new MutationObserver(()=>{
  if(!card.isConnected){
   cleanupEngage();
   detachObserver.disconnect();
  }
 });
 detachObserver.observe(document.body,{childList:true,subtree:true});

 function mountEngageWidget(targetEl,initialQuestions,initialRating){
  cleanupEngage();
  if(!mss?.mountSessionEngage)return;
  engageCtrl=mss.mountSessionEngage(targetEl,{
   sessionId:item.id,
   sessionTitle:t('Вопросы спикеру и оценка 1–5 ★','Speaker Q&A & 1–5 ★ Rating'),
   authorName:profile?.name||'',
   questions:initialQuestions,
   initialRating:initialRating||0,
   onAsk:async(_sid,{text,anonymous})=>{
    try{
     await api(path+'/qa','POST',{text,anonymous:Boolean(anonymous)});
     if(isCurrent())notice(t('Вопрос отправлен спикеру','Question sent to speaker'));
    }catch{
     try{
      await api(path+'/questions','POST',{text});
      if(isCurrent())notice(t('Вопрос отправлен организатору','Question sent to the organizer'));
     }catch(err){if(isCurrent())report(err);}
    }
   },
   onUpvote:async(_sid,qaId)=>{
    try{await api(path+'/qa/'+encodeURIComponent(qaId)+'/upvote','POST');}
    catch{/* Keep optimistic local upvote if offline */}
   },
   onRate:async(_sid,stars)=>{
    try{
     await api(path+'/rating','PUT',{value:stars});
     if(isCurrent())notice(t('Спасибо! Ваша оценка сохранена','Thank you! Your rating has been saved'));
    }catch{
     try{
      await api(path+'/rating','POST',{stars});
      if(isCurrent())notice(t('Спасибо! Ваша оценка сохранена','Thank you! Your rating has been saved'));
     }catch(err){if(isCurrent())report(err);}
    }
   },
  });
 }

 async function hydrateEngage(targetEl){
  let initialQuestions=[];
  let initialRating=0;
  try{
   const [qaRes,ratingRes]=await Promise.all([
    api(path+'/qa?limit=50&offset=0').catch(async()=>{
     const legacy=await api(path+'/questions?limit=50&offset=0').catch(()=>[]);
     return {items:Array.isArray(legacy)?legacy:[]};
    }),
    api(path+'/rating').catch(()=>null),
   ]);
   if(!isCurrent())return;
   const rawList=Array.isArray(qaRes?.items)?qaRes.items:Array.isArray(qaRes)?qaRes:[];
   initialQuestions=rawList.map(q=>({
    id:String(q.id||('q-'+Math.random().toString(36).slice(2))),
    author:q.anonymous?'':(q.author_name||q.author||t('Участник','Attendee')),
    anonymous:Boolean(q.anonymous),
    text:String(q.text||''),
    answer:String(q.answer||q.response||''),
    upvotes:Number(q.upvotes||0),
   }));
   initialRating=Number(ratingRes?.value??ratingRes?.user_rating??0)||0;
  }catch{/* Render interactive widget even when offline */}
  if(!isCurrent())return;
  engageLoaded=true;
  mountEngageWidget(targetEl,initialQuestions,initialRating);
 }

 if(mss?.mountSessionEngage){
  information.append(engageHost);
  hydrateEngage(engageHost);
 }else{
  const ratingBox=n('section',{class:'mss-rating-box'});information.append(ratingBox);
  mountSessionRating(ratingBox,{read:()=>api(path+'/rating'),write:value=>api(path+'/rating','PUT',{value}),t,isCurrent,report,openPoll});
 }

 const legacyList=n('div',{class:'mss-question-list'}), empty=n('div',{class:'mss-question-empty'},n('p',{},t('Пока нет вопросов','No questions yet'))), refresh=b(t('Обновить','Refresh'),()=>loadQuestions(true),'mss-question-refresh'), more=b(t('Ещё вопросы','More questions'),()=>loadQuestions(false),'mss-question-refresh');
 empty.append(refresh);more.hidden=true;
 const field=n('textarea',{name:'question',maxlength:'10000',rows:'1',placeholder:t('Ваш вопрос спикеру','Your question to the speaker'),'aria-label':t('Ваш вопрос спикеру','Your question to the speaker')});
 const send=n('button',{type:'submit',class:'mss-question-send','aria-label':t('Отправить вопрос','Send question')},n('img',{src:'/app/assets/native-send.svg',alt:''}));send.disabled=true;
 const form=n('form',{class:'mss-question-composer'},field,send);
 if(!mss?.mountSessionEngage) questionPanel.append(legacyList,empty,more,form);
 let loaded=false,loading=false,offset=0,sending=false;
 field.addEventListener('input',()=>{send.disabled=sending||!field.value.trim();});
 form.addEventListener('submit',async event=>{event.preventDefault();const text=field.value.trim();if(!text||sending)return;sending=true;send.disabled=true;try{await api(path+'/questions','POST',{text});if(!isCurrent())return;field.value='';notice(t('Вопрос отправлен организатору','Question sent to the organizer'));await loadQuestions(true);}catch(error){if(isCurrent())report(error);}finally{sending=false;if(isCurrent())send.disabled=!field.value.trim();}});
 async function loadQuestions(reset){if(loading)return;loading=true;refresh.disabled=more.disabled=true;try{const rows=await api(path+'/questions?limit=50&offset='+(reset?0:offset));if(!isCurrent())return;if(!Array.isArray(rows))throw new Error(t('Не удалось загрузить вопросы','Could not load questions'));if(reset){legacyList.replaceChildren();offset=0;}offset+=rows.length;for(const q of rows){const text=n('p',{},q.text||'');const answer=q.response||q.answer;legacyList.append(n('article',{class:'mss-question-item'},text,answer?n('p',{class:'mss-question-answer'},answer):null));}empty.hidden=offset>0;more.hidden=rows.length<50;loaded=true;}catch(error){if(isCurrent())report(error);}finally{loading=false;refresh.disabled=more.disabled=false;}}

 function show(name){
  const isInfo=name==='info';
  infoButton.classList.toggle('selected',isInfo);
  questionsButton.classList.toggle('selected',!isInfo);
  infoButton.setAttribute('aria-selected',String(isInfo));
  questionsButton.setAttribute('aria-selected',String(!isInfo));
  panel.setAttribute('aria-labelledby',isInfo?infoButton.id:questionsButton.id);
  if(isInfo){
   if(mss?.mountSessionEngage && !information.contains(engageHost)) information.append(engageHost);
   panel.replaceChildren(information);
  }else if(mss?.mountSessionEngage){
   questionPanel.replaceChildren(engageHost);
   panel.replaceChildren(questionPanel);
   if(!engageLoaded) hydrateEngage(engageHost);
  }else{
   panel.replaceChildren(questionPanel);
   if(!loaded)loadQuestions(true);
  }
 }

 function downloadCalendar(){if(!item.date||!item.start_time){notice(t('Дата и время не указаны','Date and time are unavailable'));return;}const esc=x=>String(x||'').replace(/\\/g,'\\\\').replace(/\n/g,'\\n').replace(/,/g,'\\,').replace(/;/g,'\\;');const stamp=time=>item.date.replace(/-/g,'')+'T'+time.replace(/:/g,'').slice(0,4)+'00';const lines=['BEGIN:VCALENDAR','VERSION:2.0','PRODID:-//Sirius Biotech Summit//Programme//RU','BEGIN:VEVENT','UID:'+esc(item.id)+'@sirius-biotech','DTSTAMP:'+new Date().toISOString().replace(/[-:]/g,'').replace(/\.\d{3}/,'') ,'DTSTART;TZID=Europe/Moscow:'+stamp(item.start_time),'DTEND;TZID=Europe/Moscow:'+stamp(item.end_time||item.start_time),'SUMMARY:'+esc(item.title),'LOCATION:'+esc(item.room),'DESCRIPTION:'+esc(item.description),'END:VEVENT','END:VCALENDAR',''];const url=URL.createObjectURL(new Blob([lines.join('\r\n')],{type:'text/calendar;charset=utf-8'}));const link=document.createElement('a');link.href=url;link.download='sirius-session.ics';document.body.append(link);link.click();link.remove();setTimeout(()=>URL.revokeObjectURL(url),1000);}
 function openPoll({initial,write,confirmed}){
  if(!isCurrent())return;
  title(t('Оцените выступление','Rate this session'),toSession);main.className='native-main mss-poll-main';
  const body=n('div',{class:'mss-poll-card'}),group=n('div',{class:'mss-poll-stars',role:'radiogroup','aria-label':t('Оцените выступление','Rate this session')}),status=n('p',{class:'mss-poll-error',role:'alert'}),submit=n('button',{type:'button',class:'mss-poll-submit'},t('Отправить','Send'));
  let selected=initial,sending=false;const stars=ratingStars(group,initial,value=>{selected=value;submit.disabled=!value;});
  body.append(n('h2',{},t('Оцените выступление','Rate this session')),group,status,submit);main.replaceChildren(body);
  submit.addEventListener('click',async()=>{if(sending||!selected)return;sending=true;submit.disabled=true;stars.forEach(star=>star.disabled=true);status.textContent='';try{const result=await write(selected);if(!isCurrent())return;if(!Number.isInteger(result.value)||result.value<1||result.value>5)throw new Error(t('Оценка не подтверждена','Rating not confirmed'));confirmed(result.value);completion(body);}catch(error){if(isCurrent()){status.textContent=error.message;submit.disabled=false;stars.forEach(star=>star.disabled=false);}}finally{sending=false;}});
 }
 function completion(body){const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');svg.setAttribute('viewBox','0 0 240 240');svg.setAttribute('aria-hidden','true');for(const [d,fill] of [['M120,220c-55.228,0 -100,-44.772 -100,-100S64.772,20 120,20s100,44.772 100,100 -44.772,100 -100,100zM120,200c44.183,0 80,-35.817 80,-80s-35.817,-80 -80,-80 -80,35.817 -80,80 35.817,80 80,80z','#e3ecf6'],['M97.929,157.071c3.905,3.905 10.237,3.905 14.142,0l55,-55c3.905,-3.905 3.905,-10.237 0,-14.142 -3.905,-3.905 -10.237,-3.905 -14.142,0L105,135.999l-22.929,-23.07c-3.905,-3.905 -10.237,-3.905 -14.142,0 -3.905,3.905 -3.905,10.237 0,14.142l30,30z','#4cd964']]){const p=document.createElementNS(svg.namespaceURI,'path');p.setAttribute('d',d);p.setAttribute('fill',fill);p.setAttribute('fill-rule','evenodd');svg.append(p);}const center=n('div',{class:'mss-poll-completion'},svg,n('h2',{},t('Спасибо!','Thank you!')));body.replaceChildren(center,b(t('Продолжить','Continue'),toSession,'mss-poll-submit'));}
 show('info');
}
