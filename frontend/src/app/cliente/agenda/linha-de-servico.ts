import { ServicoDaAgenda, ServicoDaAgendaIn } from './agenda.tipos';
import { ErrosDeCampo } from './validacoes-da-agenda';

// O rascunho de um serviço na tela (spec AG2): o que a pessoa digita, mais o que a tela precisa para mostrar (erros, "Mais opções" aberto)
export interface LinhaDeServico {
  chave: number;
  id: number | null;
  nome: string;
  duracao: number | null;
  // Duração fora da lista: mostra o campo numérico ("Outra")
  outra: boolean;
  pausaInicio: number | null;
  pausa: number | null;
  intervaloDepois: number | null;
  iaPodeMarcar: boolean;
  nota: string;
  recursoIds: number[];
  ativo: boolean;
  futuros: number;
  aberto: boolean;
  erros: ErrosDeCampo;
}

let proximaChave = 1;

export function linhaNova(nome = ''): LinhaDeServico {
  return {
    chave: proximaChave++,
    id: null,
    nome,
    duracao: null,
    outra: false,
    pausaInicio: null,
    pausa: null,
    intervaloDepois: 0,
    iaPodeMarcar: true,
    nota: '',
    recursoIds: [],
    ativo: true,
    futuros: 0,
    aberto: false,
    erros: {},
  };
}

export function linhaDoServico(s: ServicoDaAgenda, listaDeDuracoes: number[]): LinhaDeServico {
  return {
    chave: proximaChave++,
    id: s.id,
    nome: s.nome,
    duracao: s.duracao_min,
    outra: !listaDeDuracoes.includes(s.duracao_min),
    pausaInicio: s.pausa_inicio_min,
    pausa: s.pausa_min,
    intervaloDepois: s.intervalo_depois_min,
    iaPodeMarcar: s.ia_pode_marcar,
    nota: s.nota_para_ia ?? '',
    recursoIds: [...s.recurso_ids],
    ativo: s.ativo,
    futuros: s.compromissos_futuros,
    aberto: false,
    erros: {},
  };
}

export function corpoDoServico(l: LinhaDeServico): ServicoDaAgendaIn {
  return {
    nome: l.nome.trim(),
    duracao_min: l.duracao as number,
    pausa_inicio_min: l.pausaInicio,
    pausa_min: l.pausa,
    intervalo_depois_min: l.intervaloDepois ?? 0,
    ia_pode_marcar: l.iaPodeMarcar,
    nota_para_ia: l.nota.trim() ? l.nota.trim() : null,
    ativo: l.ativo,
    recurso_ids: [...l.recursoIds].sort((a, b) => a - b),
  };
}

// O que vale para "mudou?": nada de erros nem de "aberto"
export function chaveDoServico(l: LinhaDeServico): string {
  return JSON.stringify([l.id, corpoDoServico(l)]);
}

export function numeroOuNulo(valor: string): number | null {
  const limpo = valor.trim();
  if (limpo === '') return null;
  const n = Number(limpo);
  return Number.isFinite(n) ? n : NaN;
}
