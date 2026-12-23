<#if !tables?has_content><p>No entries for this selection.</p></#if>
<#list tables as t><h3>${t.title}</h3>
<#if t.chart><p class="note">Each line reads from the first year to the last. All lines share a scale. The horizontal guide marks zero.</p></#if>
<#if t.rows?has_content><table><thead><tr><th class="label" scope="col">Item</th><#list t.columns as h><th scope="col" class="numeric">${h}</th></#list></tr></thead><tbody>
<#list t.rows as r><tr><td>${r.label}<#if r.chart?has_content><img class="spark" src="${r.chart}" alt="Trend shown in the adjacent yearly values"/></#if></td>
<#list r.cells as c><td class="numeric"><a class="num<#if c.input> input</#if>" data-source="${c.element}" data-property="${c.property}" data-period="${c.period}" title="${c.element} · ${c.property} ${c.period}" href="#${c.ref}"><span>${c.text}</span> <span class="ref">${c.ref}</span></a><button type="button" class="trace-open<#if c.input> input</#if>" popovertarget="trace-${c.ref}-${t?index}-${r?index}-${c?index}-${blockKey}" aria-label="View source for ${c.text} ${c.source.unit}">${c.text}</button>
<div class="trace-panel" id="trace-${c.ref}-${t?index}-${r?index}-${c?index}-${blockKey}" popover="auto" role="region" aria-label="Figure source">
<b>Figure source</b><p>${t.title} · ${r.label}</p><p><strong>${c.text} ${c.source.unit}</strong> · <#if c.period?has_content>${c.period}<#else>No separate year on this value</#if></p>
<dl><dt>Stored value</dt><dd>${c.raw}</dd><#if !c.pointer?contains("#")><dt>File</dt><dd>${file}</dd></#if><dt>Element</dt><dd>${c.element}</dd><dt>Property</dt><dd>${c.property}</dd>
<#if c.pointer?has_content><dt>JSON location</dt><dd>${c.pointer}</dd></#if>
<#if c.source.formulaId?has_content><dt>Formula ID</dt><dd>${c.source.formulaId}</dd></#if><dt>Source type</dt><dd>${c.source.kind}</dd><#if c.source.formula?has_content><dt>Formula</dt><dd>${c.source.formula}</dd></#if></dl>
<button type="button" popovertarget="trace-${c.ref}-${t?index}-${r?index}-${c?index}-${blockKey}" popovertargetaction="hide">Back to figure</button></div></td></#list></tr></#list>
</tbody></table><#else><p>No entries for this selection.</p></#if></#list>
