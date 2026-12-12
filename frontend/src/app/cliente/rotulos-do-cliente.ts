import { descricaoDoEventoDaAgenda } from '../shared/evento-da-agenda';
import {
  DetalheAtendimento,
  ConversaAtendimento,
  EstadoAtendimento,
  EventoAtendimento,
} from '../core/api';

// Spec P, D4: a língua do dono do negócio. Nada de "técnico", "integração", "sombra", "sistema da empresa", "jid", "instância" ou "webhook".

// Spec G (G3): a marca na lista de conversas, o texto do evento e o da situação de quem a IA não responde.
export const ROTULO_IA_DESLIGADA = 'IA pausada para este contato';
export const TEXTO_DO_EVENTO_IGNORADO = 'IA pausada para este contato';
export const TEXTO_IA_NAO_RESPONDE = 'Não: as mensagens continuam chegando aqui, mas a IA não responde este contato.';

export type SituacaoDaConversa = 'ia' | 'equipe' | 'silenciada' | 'esperando';

export const ROTULO_DA_SITUACAO: Record<SituacaoDaConversa, string> = {
  ia: 'IA respondendo',
  equipe: 'Com a equipe',
  silenciada: 'IA pausada',
  esperando: 'Esperando você',
};

// Variante do otz-tag; o texto sempre acompanha (nunca só a cor).
export const TAG_DA_SITUACAO: Record<SituacaoDaConversa, string> = {
  ia: 'otz-tag--concluido',
  equipe: 'otz-tag--novo',
  silenciada: 'otz-tag--neutra',
  esperando: 'otz-tag--externo',
};

export function situacaoDaConversa(
  c: Pick<ConversaAtendimento, 'estado' | 'aguardando_humano_desde'>,
): SituacaoDaConversa {
  if (c.estado === 'humano') return c.aguardando_humano_desde ? 'esperando' : 'equipe';
  return c.estado === 'silenciada' ? 'silenciada' : 'ia';
}

// U5 lote 2 (U4): o selo da conversa e da lista. "IA respondendo" só quando a conversa deixa (estado ia, contato fora da lista "a IA
// não responde") E o número deixa (a regra única do servidor, `ia_por_numero`); conversa que deixa em número que não deixa diz
// "IA pausada neste número". Sem a resposta do número (servidor antigo, painel ainda não lido) vale só a conversa.
export const ROTULO_IA_PAUSADA_NO_NUMERO = 'IA pausada neste número';
export const ROTULO_IA_FORA_DO_HORARIO = 'IA responde fora do horário';
// Spec X lote 3 (DXL3.7): o número acompanhado tem estado próprio, nunca "IA pausada"
export const ROTULO_IA_ACOMPANHADA = 'A IA sugere, a equipe acompanha';

export function seloDaConversa(
  c: Pick<ConversaAtendimento, 'estado' | 'aguardando_humano_desde' | 'ia_desligada'>,
  numero: { responde: boolean; motivo?: string } | null,
): { situacao: SituacaoDaConversa; rotulo: string; tag: string } {
  const situacao = situacaoDaConversa(c);
  if (situacao === 'ia') {
    if (c.ia_desligada) return { situacao: 'silenciada', rotulo: ROTULO_DA_SITUACAO.silenciada, tag: TAG_DA_SITUACAO.silenciada };
    // Motivo passageiro (dentro do horário, no modo só fora do horário): não é pausa, é a regra do horário
    if (numero && !numero.responde && numero.motivo === 'dentro_do_horario')
      return { situacao: 'silenciada', rotulo: ROTULO_IA_FORA_DO_HORARIO, tag: TAG_DA_SITUACAO.silenciada };
    if (numero && !numero.responde && numero.motivo === 'sombra')
      return { situacao: 'silenciada', rotulo: ROTULO_IA_ACOMPANHADA, tag: TAG_DA_SITUACAO.silenciada };
    if (numero && !numero.responde)
      return { situacao: 'silenciada', rotulo: ROTULO_IA_PAUSADA_NO_NUMERO, tag: TAG_DA_SITUACAO.silenciada };
  }
  return { situacao, rotulo: ROTULO_DA_SITUACAO[situacao], tag: TAG_DA_SITUACAO[situacao] };
}

export const ESTADO_PARA_O_BOTAO: Record<'assumir' | 'devolver' | 'pausar', EstadoAtendimento> = {
  assumir: 'humano',
  devolver: 'ia',
  pausar: 'silenciada',
};

// O motivo que o sistema grava vira uma frase do dono do negócio. O motivo livre (o que a empresa mandou) aparece como veio.
const MOTIVOS: Record<string, string> = {
  limite_hora: 'muitas respostas em pouco tempo',
  erro_ia: 'a IA teve um problema',
  muitos_turnos: 'a conversa ficou longa',
  sem_telefone: 'não deu para identificar o telefone do contato',
  limite_custo: 'a IA atingiu o limite do plano neste mês. Fale com a gente',
  nao_associado: 'falta um ajuste no cadastro. Fale com a gente',
  falha_cadastro: 'falta um ajuste no cadastro. Fale com a gente',
};

// A fila do servidor já traz o texto da equipe técnica no lugar do código: o mesmo texto vira a frase do dono do negócio.
const TEXTO_DA_EQUIPE: Record<string, string> = {
  'limite de respostas por hora': MOTIVOS['limite_hora'],
  'falhas seguidas do sistema da empresa': MOTIVOS['erro_ia'],
  'muitas respostas automáticas seguidas': MOTIVOS['muitos_turnos'],
  'cliente sem telefone identificado': MOTIVOS['sem_telefone'],
  'limite de custo do dia': MOTIVOS['limite_custo'],
  'colaborador ou cliente não associado no sistema da empresa': MOTIVOS['nao_associado'],
  'problema de cadastro no sistema da empresa': MOTIVOS['falha_cadastro'],
  '(sem motivo)': 'sem motivo informado',
};

// O motivo que a fila ou o detalhe mostram: o código e o texto técnico viram frase; o motivo livre aparece como veio.
export function motivoDaFila(texto: string | null | undefined): string {
  const t = (texto ?? '').trim();
  return TEXTO_DA_EQUIPE[t] ?? MOTIVOS[t] ?? (t || 'sem motivo informado');
}

// O motivo da passagem para a equipe que a conversa mostra: o do último evento (com a origem dele) ou, sem evento, o que o detalhe traz.
export function motivoDaTransferencia(
  d: Pick<DetalheAtendimento, 'eventos' | 'motivo_transferencia'>,
): string {
  const ultimo = [...(d.eventos ?? [])]
    .reverse()
    .find((ev) => ev.tipo === 'estado_alterado' && ev.para === 'humano');
  const doEvento = typeof ultimo?.dados?.['motivo'] === 'string' ? ultimo.dados['motivo'] : '';
  if (ultimo && doEvento) return motivoDoCliente(doEvento, ultimo.origem);
  return motivoDaFila(d.motivo_transferencia);
}

// O motivo é um dos que o sistema grava (o código ou o texto dele na fila)? O motivo livre (da equipe ou do que a IA escreveu) não é "a IA passou".
export function motivoEhAutomatico(texto: string | null | undefined): boolean {
  const t = (texto ?? '').trim();
  return t !== '(sem motivo)' && (t in TEXTO_DA_EQUIPE || t in MOTIVOS);
}

export function motivoDoCliente(motivo: string | null | undefined, origem: string): string {
  const texto = (motivo ?? '').trim();
  if (!texto) return 'sem motivo informado';
  return origem === 'sistema' ? (MOTIVOS[texto] ?? texto) : texto;
}

// Uma linha da conversa para quem não é da equipe técnica; null para o que a dona não precisa ver.
export function eventoDoCliente(ev: EventoAtendimento): string | null {
  if (ev.tipo === 'estado_alterado') {
    if (ev.para === 'humano') {
      const motivo = typeof ev.dados?.['motivo'] === 'string' ? ev.dados['motivo'] : '';
      return ev.origem === 'ia' || ev.origem === 'sistema'
        ? `A IA passou para a equipe: ${motivoDoCliente(motivo, ev.origem)}`
        : 'Você assumiu a conversa';
    }
    if (ev.para === 'ia') return 'A conversa voltou para a IA';
    if (ev.para === 'silenciada') return 'A IA foi pausada nesta conversa';
  }
  const daAgenda = descricaoDoEventoDaAgenda(ev);
  if (daAgenda) return daAgenda;
  if (ev.tipo === 'bloqueado') return 'Contato bloqueado';
  if (ev.tipo === 'ignorado_pela_lista') return TEXTO_DO_EVENTO_IGNORADO;
  return null;
}

export function situacaoDoDetalhe(
  d: Pick<DetalheAtendimento, 'estado' | 'aguardando_humano_desde'>,
): SituacaoDaConversa {
  return situacaoDaConversa(d);
}

// Como a IA responde (spec P, D6), na língua do dono do negócio. "acompanhado" é o que a equipe configurou: só ela muda.
export const ROTULO_DO_COMO_RESPONDE: Record<string, { titulo: string; texto: string }> = {
  ia_primeiro: { titulo: 'A IA responde primeiro', texto: 'A IA atende assim que o cliente escreve; a equipe assume quando quiser.' },
  humano_primeiro: {
    titulo: 'A equipe responde primeiro',
    texto: 'A equipe responde; se demorar, a IA cobre a demora.',
  },
  so_fora_do_horario: { titulo: 'A IA só fora do horário', texto: 'Dentro do horário a equipe atende; fora dele a IA responde.' },
  desligado: { titulo: 'IA pausada', texto: 'A IA não responde; as mensagens continuam guardadas.' },
  acompanhado: {
    titulo: 'Acompanhado pela equipe Deu Retorno',
    texto: 'A IA sugere, a equipe do Deu Retorno acompanha este número. Para mudar, fale com a gente.',
  },
};
