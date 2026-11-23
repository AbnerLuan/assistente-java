// QA volta 8, 3ª rodada: a chave de sequência da linha do tempo (jid:/nome:) não pode juntar
// autores diferentes, por mais que o nome imite o prefixo, o jid ou o separador "|".
import { Mensagem } from '../../core/api';
import { montarLinhaDoTempo } from './linha-do-tempo';

const G = '120363000000000055-1600000000@g.us';
const ANA = '5511900000001@s.whatsapp.net';
const AGORA = new Date(2026, 8, 30, 12, 0, 0);

function msg(id: number, extra: Partial<Mensagem> = {}): Mensagem {
  return {
    id,
    jid: G,
    papel: 'user',
    autor_jid: null,
    autor_nome: null,
    conteudo: `cru ${id}`,
    criado_em: '2026-09-10T10:00:00',
    tipo: 'texto',
    autor: null,
    texto: `mensagem ${id}`,
    ...extra,
  };
}

function inicios(mensagens: Mensagem[]) {
  return montarLinhaDoTempo(mensagens, AGORA).map((i) => [i.inicioDeSequencia, i.autor]);
}

describe('QA3 chave de sequência por autor', () => {
  it('nome "jid:<jid>" sem número não se junta ao participante com aquele jid', () => {
    expect(
      inicios([
        msg(1, { autor_jid: ANA, autor: 'Ana' }),
        msg(2, { autor_jid: '', autor: `jid:${ANA}` }),
        msg(3, { autor_jid: ANA, autor: 'Ana' }),
      ]),
    ).toEqual([
      [true, 'Ana'],
      [true, `jid:${ANA}`],
      [true, 'Ana'],
    ]);
  });

  it('nome "nome:Ana" e jid "nome:Ana" não colidem com o nome Ana', () => {
    expect(
      inicios([
        msg(1, { autor_jid: '', autor: 'Ana' }),
        msg(2, { autor_jid: '', autor: 'nome:Ana' }),
        msg(3, { autor_jid: 'nome:Ana', autor: 'X' }),
        msg(4, { autor_jid: null, autor: 'Ana' }),
      ]),
    ).toEqual([
      [true, 'Ana'],
      [true, 'nome:Ana'],
      [true, 'X'],
      [true, 'Ana'],
    ]);
  });

  it('nome com "|" e cara de data não forja a chave de outro autor/dia', () => {
    expect(
      inicios([
        msg(1, { autor_jid: '', autor: 'Ana|2026-09-10', criado_em: null }),
        msg(2, { autor_jid: '', autor: 'Ana', criado_em: null }),
        msg(3, { autor_jid: '', autor: 'Ana|sem', criado_em: '2026-09-10T10:00:00' }),
        msg(4, { autor_jid: '', autor: 'Ana', criado_em: '2026-09-10T10:00:00' }),
        msg(5, { autor_jid: '', autor: 'true|nome:Ana', criado_em: '2026-09-10T10:00:00' }),
      ]),
    ).toEqual([
      [true, 'Ana|2026-09-10'],
      [true, 'Ana'],
      [true, 'Ana|sem'],
      [true, 'Ana'],
      [true, 'true|nome:Ana'],
    ]);
  });

  it('mesmo jid, mesmo dia: uma sequência só, mesmo com o nome trocado no meio', () => {
    expect(
      inicios([
        msg(1, { autor_jid: ANA, autor: 'Ana' }),
        msg(2, { autor_jid: ANA, autor: 'jid:outro' }),
      ]),
    ).toEqual([
      [true, 'Ana'],
      [false, null],
    ]);
  });

  it('assistente no meio quebra a sequência; assistente nunca mostra autor', () => {
    const itens = montarLinhaDoTempo(
      [
        msg(1, { autor_jid: ANA, autor: 'Ana' }),
        msg(2, { papel: 'assistant', autor_jid: null, autor: 'jid:' + ANA }),
        msg(3, { autor_jid: ANA, autor: 'Ana' }),
      ],
      AGORA,
    );
    expect(itens.map((i) => [i.inicioDeSequencia, i.autor])).toEqual([
      [true, 'Ana'],
      [true, null],
      [true, 'Ana'],
    ]);
  });

  it('texto exibido é o da API (com barra e colchete parecido), não o conteúdo cru', () => {
    const itens = montarLinhaDoTempo(
      [
        msg(1, { tipo: 'texto', texto: '\\[áudio] digitado', conteudo: '[x] \\\\[áudio] digitado' }),
        msg(2, { tipo: 'texto', texto: '【áudio】 x' }),
        msg(3, { tipo: undefined, texto: undefined, conteudo: '[áudio] cru' }),
      ],
      AGORA,
    );
    expect(itens.map((i) => [i.tipo, i.texto])).toEqual([
      ['texto', '\\[áudio] digitado'],
      ['texto', '【áudio】 x'],
      ['texto', '[áudio] cru'],
    ]);
  });
});
