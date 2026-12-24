var t=[],n={add(e){t.push(new Date().toLocaleTimeString("en-GB")+"  "+String(e).replace(/https?:\/\/\S+/g,"(link)")),t.length>300&&t.shift()},text:()=>t.join(`
`)};export{n as a};
