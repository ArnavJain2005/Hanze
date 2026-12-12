<table><thead><tr><th scope="col">Participant</th><th scope="col">Role</th></tr></thead><tbody>
<#list actors as a><tr><td><#if a.logo?has_content><img class="logo" alt="" src="${a.logo}"/></#if>${a.name}</td><td>${a.role}</td></tr></#list>
</tbody></table>
