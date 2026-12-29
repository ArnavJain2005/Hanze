<html xmlns="http://www.w3.org/1999/xhtml" lang="en">
<head><meta charset="utf-8"/><meta name="viewport" content="width=device-width, initial-scale=1"/>
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'"/>
<title>${modelName} | Smart Report</title>
<style>
@page {size:A4; margin:16mm 14mm 17mm; @bottom-left {content:"SMART REPORT GENERATOR";font-family:ReportSans,sans-serif;font-size:8pt;color:#596b66} @bottom-right {content:"Page " counter(page) " of " counter(pages);font-family:ReportSans,sans-serif;font-size:8pt;color:#596b66}}
* {box-sizing:border-box} body{margin:0 auto;max-width:920px;color:#1c322e;font:10pt/1.45 ReportSans,Arial,sans-serif;background:white}
@media screen {body{padding:24px 22px 48px} a:focus{outline:2px solid #a83d16} :target{background:#fff0c9}}
h1,h2,h3{page-break-after:avoid;line-height:1.2} h1{font-size:26pt;margin:16pt 0 7pt;color:#113c33} h2{border-top:2px solid #2a6555;padding-top:9pt;margin:18pt 0 8pt;font-size:17pt}
h3{font-size:11pt;margin:10pt 0 5pt}p{margin:4pt 0 8pt}.kicker{color:#48695e;font-size:8pt;letter-spacing:1px} .note{color:#49605a;font-size:9pt}
table{border-collapse:collapse;width:100%;table-layout:fixed;margin:0 0 12pt;-fs-table-paginate:paginate}
td,th{padding:5pt 4pt;text-align:left;vertical-align:middle;border-bottom:1px solid #d5e1db;word-wrap:break-word}
thead{display:table-header-group;background:#e4eee9;color:#244c42} tr{page-break-inside:avoid}
.numeric{font-size:8pt;text-align:right}.num{color:#1c5045;text-decoration:none}.input{background:#fbf2de}.ref{font-size:6pt;color:#49645b;white-space:nowrap}
.label{width:29%}.logo{width:23px;height:23px;vertical-align:middle;margin-right:7px}
.spark{width:100px;height:24px;display:block;margin-top:4px}
.visuals{margin-top:16pt}.visual-card{page-break-inside:avoid;margin:10pt 0 14pt;padding:10pt;border:1px solid #d5e1db;border-radius:6px;background:#fbfdfc}.visual-card h3{margin-top:0}.visual-img{width:100%;height:auto;display:block;margin-top:6pt}.visual-long{page-break-inside:auto}.visual-page{page-break-inside:avoid}.visual-refs{margin:6pt 0 0;font-size:7.5pt}
.appendix{page-break-before:always}.source{font-size:8.5pt}.source th:first-child{width:10%}.source th:last-child{width:35%}.quiet{color:#52665f}
.trace-open,.trace-panel,.source-toggle,.source-index-label{display:none}
@media screen {
 @supports selector(:popover-open){
 .source-toggle,.source-index-label{display:inline-block;cursor:pointer}.source-index-label{font-size:11pt;margin-left:6px}.source-toggle:not(:checked)~.source-list{display:none}
 .numeric a.num{display:none}.trace-open{display:inline;color:#18533f;background:transparent;border:0;border-bottom:1px dotted #46735c;padding:2px 0;font:inherit;cursor:pointer}.trace-open.input{background:#fbf2de}
 .trace-panel:popover-open{display:block;position:fixed;inset:auto 12px 12px auto;margin:0;width:min(380px,calc(100% - 24px));max-height:82vh;overflow:auto;border:1px solid #719786;border-radius:12px;padding:18px;background:#fff;color:#203a30;text-align:left;font:14px/1.45 Arial,sans-serif;box-shadow:0 4px 30px #193d3638;overflow-wrap:anywhere}
 .trace-panel dl{display:grid;grid-template-columns:90px 1fr;gap:5px}.trace-panel dt{color:#506358}.trace-panel dd{margin:0}.trace-panel button{cursor:pointer;padding:6px 12px}
 }}
</style></head><body><div class="kicker">SMART REPORT GENERATOR</div><p class="note">${note}</p>
