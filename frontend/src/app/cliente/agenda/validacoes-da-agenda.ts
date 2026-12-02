import { HttpErrorResponse } from '@angular/common/http';
import { DiaEditavel, ROTULO_DO_DIA } from '../editor-de-horario';
import {
  DURACAO_MAXIMA,
  DURACAO_MINIMA,
  LIMITE_DA_NOTA,
  LIMITE_DO_NOME_DA_PESSOA,
  LIMITE_DO_NOME_DO_SERVICO,
} from './agenda.tipos';

// Spec AG2, CAG2.2: as mesmas regras do servidor, em português, antes de gravar. Cada função devolve campo -> mensagem (vazio = válido).
export type ErrosDeCampo = Record<string, string>;

export interface DadosDoServico {
  nome: string;
  duracao: number | null;
  pausaInicio: number | null;
  pausa: number | null;
  intervaloDepois: number | null;
  nota: string;
}

const inteiro = (v: unknown): v is number => typeof v === 'number' && Number.isInteger(v);

export function validarServico(s: DadosDoServico): ErrosDeCampo {
  const erros: ErrosDeCampo = {};
  const nome = s.nome.trim();
  if (!nome) erros['nome'] = 'Digite o nome do serviço.';
  else if ([...nome].length > LIMITE_DO_NOME_DO_SERVICO)
    erros['nome'] = `O nome pode ter até ${LIMITE_DO_NOME_DO_SERVICO} letras.`;

  const d = s.duracao;
  if (!inteiro(d)) erros['duracao_min'] = 'Escolha quanto tempo dura.';
  else if (d < DURACAO_MINIMA || d > DURACAO_MAXIMA)
    erros['duracao_min'] = `A duração deve ficar entre ${DURACAO_MINIMA} e ${DURACAO_MAXIMA} minutos.`;

  const temInicio = s.pausaInicio !== null;
  const temPausa = s.pausa !== null;
  if (temInicio !== temPausa) {
    erros[temInicio ? 'pausa_min' : 'pausa_inicio_min'] = 'Informe os dois: quando a pausa começa e quanto dura.';
  } else if (temInicio && temPausa) {
    const inicio = s.pausaInicio as number;
    const pausa = s.pausa as number;
    if (!inteiro(inicio) || inicio < DURACAO_MINIMA)
      erros['pausa_inicio_min'] = `A pausa começa depois de pelo menos ${DURACAO_MINIMA} minutos do serviço.`;
    if (!inteiro(pausa) || pausa < DURACAO_MINIMA)
      erros['pausa_min'] = `A pausa deve durar pelo menos ${DURACAO_MINIMA} minutos.`;
    if (!erros['pausa_inicio_min'] && !erros['pausa_min'] && inteiro(d) && inicio + pausa > d - DURACAO_MINIMA)
      erros['pausa_min'] = `A pausa precisa acabar pelo menos ${DURACAO_MINIMA} minutos antes do fim do serviço.`;
  }

  const intervalo = s.intervaloDepois ?? 0;
  if (!inteiro(intervalo) || intervalo < 0 || intervalo > 120)
    erros['intervalo_depois_min'] = 'O tempo de arrumação vai de 0 a 120 minutos.';

  if ([...s.nota].length > LIMITE_DA_NOTA)
    erros['nota_para_ia'] = `A nota para a IA pode ter até ${LIMITE_DA_NOTA} letras.`;
  return erros;
}

export function validarNomeDaPessoa(nome: string, rotulo = 'o nome'): string | null {
  const limpo = nome.trim();
  if (!limpo) return `Digite ${rotulo}.`;
  if ([...limpo].length > LIMITE_DO_NOME_DA_PESSOA)
    return `O nome pode ter até ${LIMITE_DO_NOME_DA_PESSOA} letras.`;
  return null;
}

// Faixa invertida ou sobreposta: dia -> mensagem
export function validarDias(dias: DiaEditavel[]): ErrosDeCampo {
  const erros: ErrosDeCampo = {};
  for (const d of dias) {
    if (!d.aberto) continue;
    const faixas = d.faixas.filter(([a, b]) => a || b);
    const nome = ROTULO_DO_DIA[d.dia];
    if (faixas.some(([a, b]) => !a || !b)) {
      erros[d.dia] = `${nome}: preencha o começo e o fim de cada faixa.`;
      continue;
    }
    if (faixas.some(([a, b]) => a >= b)) {
      erros[d.dia] = `${nome}: o fim precisa ser depois do começo.`;
      continue;
    }
    const ordenadas = [...faixas].sort((x, y) => x[0].localeCompare(y[0]));
    for (let i = 1; i < ordenadas.length; i++) {
      if (ordenadas[i][0] < ordenadas[i - 1][1]) {
        erros[d.dia] = `${nome}: as faixas não podem se sobrepor.`;
        break;
      }
    }
  }
  return erros;
}

// O 422 do servidor ({"detail": [{loc: ["body", campo], msg}]}) vira campo -> mensagem; sem campo, a mensagem geral fica em "_"
export function errosDoServidor(erro: unknown, padrao: string): ErrosDeCampo {
  if (erro instanceof HttpErrorResponse) {
    const detalhe = (erro.error as { detail?: unknown } | null)?.detail;
    if (Array.isArray(detalhe)) {
      const erros: ErrosDeCampo = {};
      for (const item of detalhe as { loc?: unknown; msg?: unknown }[]) {
        const campo = Array.isArray(item.loc) ? String(item.loc[item.loc.length - 1] ?? '') : '';
        const msg = typeof item.msg === 'string' && item.msg.trim() ? item.msg : padrao;
        const chave = campo && campo !== 'body' ? campo : '_';
        erros[chave] = erros[chave] ? `${erros[chave]} ${msg}` : msg;
      }
      if (Object.keys(erros).length) return erros;
    }
    if (typeof detalhe === 'string' && detalhe.trim()) return { _: detalhe };
    if (erro.status === 0) return { _: 'Sem conexão com o servidor.' };
  }
  return { _: padrao };
}
