const k=require(process.argv[2]), assert=require("node:assert");
let opts={displayMode:true,throwOnError:true,trust:false,maxExpand:100,maxSize:12};
for(const t of ["x^2","b_2","f^{\\prime}(x)","\\frac{1}{2}","\\sqrt{x+1}"])assert(k.renderToString(t,opts).includes("katex-html"));
assert.throws(()=>k.renderToString("\\frac{1}{",opts)); console.log(k.version,"5 valid, 1 invalid OK")
