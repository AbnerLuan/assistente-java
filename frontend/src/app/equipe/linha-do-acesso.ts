import { FichaAcesso } from '../core/api';
import { diaSp, horaSp } from '../shared/formatos-da-equipe';

// Spec U5 lote 3, U7: a linha de "Acessos da equipe" da ficha: "30/11, 07:29 a 07:42 · Administrador · só ver · 12 aberturas". Sem fim (ainda aberto) fica "desde 07:29"; o que passou da validade sem
// ser encerrado diz "venceu sem encerrar". Função pura: nada lê o relógio.
export function linhaDoAcesso(a: FichaAcesso): string {
  const dia = diaSp(a.aberto_em).slice(0, 5);
  const inicio = horaSp(a.aberto_em);
  const fim = a.fim ? horaSp(a.fim) : null;
  const mesmoDia = !a.fim || diaSp(a.fim) === diaSp(a.aberto_em);
  const periodo = !fim ? `${dia}, desde ${inicio}` : mesmoDia ? `${dia}, ${inicio} a ${fim}` : `${dia}, ${inicio} a ${diaSp(a.fim).slice(0, 5)}, ${fim}`;
  const aberturas = a.aberturas ?? 1;
  const partes = [periodo, a.membro, a.modo === 'editar' ? 'editar' : 'só ver'];
  if (a.motivo) partes.push(a.motivo);
  partes.push(`${aberturas} ${aberturas === 1 ? 'abertura' : 'aberturas'}`);
  const situacao = a.situacao ?? (a.encerrado_em ? 'encerrado' : 'aberto');
  if (situacao === 'aberto') partes.push('aberto');
  if (situacao === 'vencido') partes.push('venceu sem encerrar');
  return partes.join(' · ');
}
