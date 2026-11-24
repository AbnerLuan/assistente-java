// "5542999998888" → "42 99999-8888"; sem o nono dígito → "42 9999-8888"; outros como vieram.
export function telefoneLegivel(telefone: string): string {
  const d = /^\d+$/.test(telefone) ? telefone : '';
  if (d.startsWith('55') && d.length === 13) return `${d.slice(2, 4)} ${d.slice(4, 9)}-${d.slice(9)}`;
  if (d.startsWith('55') && d.length === 12) return `${d.slice(2, 4)} ${d.slice(4, 8)}-${d.slice(8)}`;
  return telefone;
}

// Mesma regra de canal.telefone_do_jid (backend): só o jid de pessoa tem telefone.
const JID_PESSOA = /^(\d{8,20})(?::\d+)?@s\.whatsapp\.net$/;

// O jid como a pessoa lê: telefone, "Contato sem telefone" (@lid) ou o valor como veio.
export function contatoLegivel(jid: string): string {
  const pessoa = JID_PESSOA.exec(jid);
  if (pessoa) return telefoneLegivel(pessoa[1]);
  if (jid.endsWith('@lid')) return 'Contato sem telefone';
  return jid;
}

// Spec 40, D2: o chat como a pessoa o conhece. O apelido vem primeiro; sem ele, telefone formatado
// (pessoa), "Grupo" ou "Contato do WhatsApp" (@lid). O jid cru só aparece em "Detalhes técnicos".
export function nomeDoChat(jid: string, apelido?: string | null): string {
  // Tolerante a entrada fora do contrato (campo ausente na resposta da API)
  const nome = typeof apelido === 'string' ? apelido.trim() : '';
  if (nome) return nome;
  if (typeof jid !== 'string') return 'Contato do WhatsApp';
  if (JID_PESSOA.test(jid)) return contatoLegivel(jid);
  if (jid.endsWith('@g.us')) return 'Grupo';
  if (jid.endsWith('@lid')) return 'Contato do WhatsApp';
  return jid;
}
