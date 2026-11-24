// QA da spec 04 (painel): detalhe da conversa do atendimento (AtendimentoConversaPage).
// Ataques: id inválido na rota, 404/500/sem conexão, histórico com os três lados (cores e rótulos
// para leitor de tela), mídia/áudio/imagem, eventos com tipo/origem fora do contrato, mudar estado
// (200/404/422, duplo clique), bloqueio com confirmação (cancelar não chama a API) e erros,
// desbloqueio com jid de @lid/hífen na URL, polling de 10 s que para ao destruir, troca de conversa
// com resposta atrasada, nomes com emoji/RTL.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subject } from 'rxjs';
import { DetalheAtendimento, EventoAtendimento, MensagemAtendimento } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Avisos } from '../shared/avisos';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { AtendimentoConversaPage } from './atendimento-conversa.page';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento';

function msg(id: number, papel: MensagemAtendimento['papel'], texto: string, extra: Partial<MensagemAtendimento> = {}): MensagemAtendimento {
  return { id, papel, tipo: 'texto', texto, autor_nome: null, criado_em: `2026-10-16T09:${String(id).padStart(2, '0')}:00`, ...extra };
}

function evento(id: number, extra: Partial<EventoAtendimento> = {}): EventoAtendimento {
  return {
    id,
    tipo: 'estado_alterado',
    de: 'ia',
    para: 'humano',
    origem: 'atendente_mensagem',
    dados: {},
    criado_em: '2026-10-16T09:05:00',
    ...extra,
  };
}

function detalhe(extra: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 10,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    jid: '5542999990010@s.whatsapp.net',
    nome: 'Maria',
    estado: 'ia',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:03:00',
    bloqueado: false,
    ultima_mensagem: 'oi',
    mensagens: [
      msg(1, 'user', 'Oi, quero um orçamento', { autor_nome: 'Maria' }),
      msg(2, 'atendente', 'Bom dia! Já te passo.'),
      msg(3, 'assistant', 'Resposta da IA'),
    ],
    eventos: [],
    ...extra,
  };
}

class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  readonly respostas: Subject<boolean>[] = [];
  perguntar = vi.fn((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    const s = new Subject<boolean>();
    this.respostas.push(s);
    return s.asObservable();
  });
  responder(sim: boolean): void {
    const s = this.respostas.at(-1)!;
    s.next(sim);
    s.complete();
  }
}

let http: HttpTestingController;
let confirmacao: ConfirmacaoFalsa;

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function pedidoDetalhe(id = 10): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/${id}`);
}

function pedidosDetalhe(id = 10): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === `${BASE}/conversas/${id}`);
}

function pedidosLista(): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === `${BASE}/conversas`);
}

async function abrir(d: DetalheAtendimento | null = detalhe(), id: unknown = 10): Promise<ComponentFixture<AtendimentoConversaPage>> {
  const f = TestBed.createComponent(AtendimentoConversaPage);
  f.componentRef.setInput('id', id);
  await bombear(f);
  if (d) {
    pedidoDetalhe(d.conversa_id).flush(d);
    await bombear(f);
  }
  return f;
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`botão "${rotulo}" não encontrado (${Array.from(el(f).querySelectorAll('button')).map(texto).join(' | ')})`);
  return b;
}

function rotulosDosBotoes(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('button')).map(texto);
}

function itens(f: ComponentFixture<unknown>): HTMLElement[] {
  return Array.from(el(f).querySelectorAll<HTMLElement>('ol[aria-label="Mensagens"] > li[data-lado]'));
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 detalhe: carga', () => {
  for (const id of ['abc', '-1', '1.5', '', '   ', '1e3', '9007199254740993', '10/../11', '0x0a']) {
    it(`id inválido na rota (${JSON.stringify(id)}): erro na tela e nenhuma chamada`, async () => {
      const f = await abrir(null, id);
      const alerta = el(f).querySelector('[role="alert"]')!;
      expect(texto(alerta)).toContain('Conversa inválida');
      // Spec 20 (decisão 4.3, CA20.13): sem "Tentar de novo", com o link "Voltar à lista"
      expect(rotulosDosBotoes(f)).not.toContain('Tentar de novo');
      const voltar = Array.from(alerta.querySelectorAll('a')).find((a) => texto(a) === 'Voltar à lista');
      expect(voltar?.getAttribute('href')).toBe('/atendimento');
      http.expectNone(() => true);
      vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
      http.expectNone(() => true);
      f.destroy();
    });
  }

  it('carregando e depois o cabeçalho com nome, jid, número (link para a config) e selo', async () => {
    const f = await abrir(null);
    expect(texto(el(f))).toContain('Carregando conversa');
    pedidoDetalhe().flush(detalhe({ estado: 'humano' }));
    await bombear(f);
    expect(texto(el(f).querySelector('h2'))).toBe('Maria');
    expect(texto(el(f))).toContain('42 99999-0010');
    const link = Array.from(el(f).querySelectorAll('a')).find((a) => texto(a) === 'João - Vendas');
    expect(link?.getAttribute('href')).toBe('/numeros/2'); // Spec 38 (CA38.5)
    expect(texto(el(f).querySelector('app-selo-estado'))).toBe('Estado: Colaborador');
    f.destroy();
  });

  it('404: erro na tela com o detail e "Tentar de novo"', async () => {
    const f = await abrir(null);
    pedidoDetalhe().flush({ detail: 'Conversa não encontrada' }, { status: 404, statusText: 'Not Found' });
    await bombear(f);
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('Conversa não encontrada');
    botao(f, 'Tentar de novo').click();
    await bombear(f);
    pedidoDetalhe().flush(detalhe());
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(itens(f).length).toBe(3);
    f.destroy();
  });

  it('sem conexão: "Sem conexão com o servidor."', async () => {
    const f = await abrir(null);
    pedidoDetalhe().error(new ProgressEvent('error'));
    await bombear(f);
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('Sem conexão com o servidor.');
    f.destroy();
  });

  it('conversa vazia: sem histórico e sem eventos, com as mensagens de vazio', async () => {
    const f = await abrir(detalhe({ mensagens: [], eventos: [], nome: null }));
    expect(texto(el(f))).toContain('Nenhuma mensagem ainda');
    expect(texto(el(f))).toContain('Nenhuma mudança de estado ainda.');
    expect(texto(el(f).querySelector('h2'))).toBe('Sem nome');
    f.destroy();
  });

  it('nome e apelido do número com emoji/RTL/HTML aparecem como texto', async () => {
    const f = await abrir(
      detalhe({
        nome: 'Zé 🚀 <script>x</script>',
        numero_apelido: 'متجر 🏪',
        mensagens: [msg(1, 'user', 'olá 👋🏽 ‮abc'), msg(2, 'atendente', '<b>negrito</b>')],
      }),
    );
    expect(texto(el(f).querySelector('h2'))).toBe('Zé 🚀 <script>x</script>');
    expect(el(f).querySelector('h2 script')).toBeNull();
    expect(texto(el(f))).toContain('متجر 🏪');
    expect(texto(itens(f)[0])).toContain('olá 👋🏽');
    expect(itens(f)[1].querySelector('b')).toBeNull();
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 detalhe: histórico com três lados', () => {
  it('cada lado tem data-lado, bolha própria e a tag do autor com texto', async () => {
    const f = await abrir();
    const [cliente, atendente, ia] = itens(f);
    expect(cliente.getAttribute('data-lado')).toBe('contato');
    expect(atendente.getAttribute('data-lado')).toBe('atendente');
    expect(ia.getAttribute('data-lado')).toBe('ia');

    // Spec 20: a bolha é o app-bolha-mensagem, com a classe do lado
    const bolha = (li: HTMLElement) => li.querySelector<HTMLElement>('.bolha-mensagem')!;
    for (const [li, lado] of [[cliente, 'contato'], [atendente, 'atendente'], [ia, 'ia']] as const) {
      expect(bolha(li).classList).toContain(`bolha-mensagem--${lado}`);
    }
    // Colaborador não pode ser confundido com a IA.
    expect(bolha(atendente).className).not.toBe(bolha(ia).className);

    const autor = (li: HTMLElement) => texto(li.querySelector('[data-autor]'));
    expect(autor(cliente)).toBe('Cliente');
    expect(autor(atendente)).toBe('Colaborador');
    expect(autor(ia)).toBe('IA');
    f.destroy();
  });

  it('cliente de um lado; colaborador e IA do outro, com a tag do autor (ícone aria-hidden) em toda bolha', async () => {
    const f = await abrir();
    const [cliente, atendente, ia] = itens(f);
    const bolha = (li: HTMLElement) => li.querySelector<HTMLElement>('.bolha-mensagem')!;
    expect(bolha(cliente).classList).toContain('bolha-mensagem--contato');
    expect(bolha(atendente).classList).toContain('bolha-mensagem--atendente');
    expect(bolha(ia).classList).toContain('bolha-mensagem--ia');
    for (const li of [cliente, atendente, ia]) {
      const tag = li.querySelector<HTMLElement>('[data-autor]')!;
      expect(tag.querySelector('i.pi')!.getAttribute('aria-hidden')).toBe('true');
    }
    f.destroy();
  });

  it('atendente seguido de IA: duas sequências (não se juntam por serem "não cliente")', async () => {
    const f = await abrir(
      detalhe({
        mensagens: [msg(1, 'atendente', 'a1'), msg(2, 'atendente', 'a2'), msg(3, 'assistant', 'ia1'), msg(4, 'atendente', 'a3')],
      }),
    );
    const rotulos = itens(f).map((li) => texto(li.querySelector('[data-autor]')));
    expect(rotulos).toEqual(['Colaborador', 'Colaborador', 'IA', 'Colaborador']);
    f.destroy();
  });

  it('ordem cronológica pelo id, mesmo com a API mandando fora de ordem', async () => {
    const f = await abrir(detalhe({ mensagens: [msg(3, 'assistant', 'c'), msg(1, 'user', 'a'), msg(2, 'atendente', 'b')] }));
    expect(itens(f).map((li) => texto(li.querySelector('p')))).toEqual(['a', 'b', 'c']);
    f.destroy();
  });

  it('áudio com ícone e "Transcrição de áudio:"; imagem e mídia com marcador; mídia sem legenda só "[mídia]"', async () => {
    const f = await abrir(
      detalhe({
        mensagens: [
          msg(1, 'user', 'transcrição aqui', { tipo: 'audio' }),
          msg(2, 'user', 'foto do produto', { tipo: 'imagem' }),
          msg(3, 'user', 'contrato.pdf', { tipo: 'midia' }),
          msg(4, 'user', '', { tipo: 'midia' }),
          msg(5, 'atendente', 'segue', { tipo: 'midia' }),
        ],
      }),
    );
    const li = itens(f);
    expect(li[0].querySelector('i.pi-microphone')).not.toBeNull();
    expect(texto(li[0])).toContain('Transcrição de áudio:');
    expect(texto(li[1].querySelector('p'))).toBe('[imagem] foto do produto');
    expect(texto(li[2].querySelector('p'))).toBe('[mídia] contrato.pdf');
    expect(li[2].querySelector('p')!.classList).toContain('bolha-mensagem__texto--midia');
    expect(texto(li[3].querySelector('p'))).toBe('[mídia]');
    expect(texto(li[4].querySelector('p'))).toBe('[mídia] segue');
    f.destroy();
  });

  it('papel fora do contrato não quebra: cai como IA', async () => {
    const f = await abrir(detalhe({ mensagens: [msg(1, 'sistema' as never, 'x')] }));
    expect(itens(f)[0].getAttribute('data-lado')).toBe('ia');
    f.destroy();
  });

  it('criado_em null ou inválido: sem hora e separador "Histórico importado", sem exceção', async () => {
    const f = await abrir(detalhe({ mensagens: [msg(1, 'user', 'x', { criado_em: null }), msg(2, 'atendente', 'y', { criado_em: 'ontem' })] }));
    expect(itens(f).length).toBe(2);
    expect(el(f).querySelector('ol[aria-label="Mensagens"] time')).toBeNull();
    expect(texto(el(f))).toContain('Histórico importado');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 detalhe: eventos', () => {
  it('descreve tipo, de → para com rótulo e origem traduzida', async () => {
    const f = await abrir(
      detalhe({
        eventos: [
          evento(1),
          evento(2, { tipo: 'bloqueado', de: 'humano', para: 'silenciada', origem: 'bloqueio' }),
          evento(3, { tipo: 'desbloqueado', de: 'silenciada', para: 'humano', origem: 'painel' }),
        ],
      }),
    );
    const linhas = Array.from(el(f).querySelectorAll('table[aria-label="Eventos"] tbody tr')).map(texto);
    expect(linhas[0]).toContain('Estado alterado: IA → Colaborador (mensagem do colaborador)');
    expect(linhas[1]).toContain('Contato bloqueado: Colaborador → Silenciada (bloqueio do contato)');
    expect(linhas[2]).toContain('Contato desbloqueado: Silenciada → Colaborador (pelo painel)');
    expect(linhas[0]).toContain('16/10 09:05');
    f.destroy();
  });

  it('tipo, estado e origem fora do contrato aparecem crus; de/para nulos não mostram seta', async () => {
    const f = await abrir(
      detalhe({
        eventos: [
          evento(1, { tipo: 'transferido', de: 'ia', para: 'fila', origem: 'robô 🤖' }),
          evento(2, { tipo: 'nota', de: null, para: null, origem: 'sistema' }),
          evento(3, { tipo: 'x', de: null, para: 'ia', origem: 'painel' }),
        ],
      }),
    );
    const linhas = Array.from(el(f).querySelectorAll('table[aria-label="Eventos"] tbody tr')).map(texto);
    expect(linhas[0]).toContain('transferido: IA → fila (robô 🤖)');
    expect(linhas[1]).toContain('nota (pelo sistema)');
    expect(linhas[1]).not.toContain('→');
    expect(linhas[2]).toContain('x: ? → IA (pelo painel)');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 detalhe: mudar estado', () => {
  it('o botão do estado atual não aparece; os outros dois sim', async () => {
    const f = await abrir(detalhe({ estado: 'ia' }));
    const b = rotulosDosBotoes(f);
    // Spec 37 (D9): os verbos agora são "Assumir conversa" e "Devolver à IA"
    expect(b).not.toContain('Devolver à IA');
    expect(b).not.toContain('Passar para a IA');
    expect(b).not.toContain('Passar para o colaborador');
    expect(b).toContain('Assumir conversa');
    expect(b).toContain('Silenciar');
    f.destroy();
  });

  it('200: POST com {estado}, aviso de sucesso e recarrega detalhe e lista em silêncio', async () => {
    const f = await abrir();
    botao(f, 'Assumir conversa').click();
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'POST' && x.url === `${BASE}/conversas/10/estado`);
    expect(r.request.body).toEqual({ estado: 'humano' });
    // Enquanto espera, os botões ficam desabilitados.
    expect(botao(f, 'Silenciar').disabled).toBe(true);
    r.flush({ ...detalhe({ estado: 'humano' }) });
    await bombear(f);
    expect(avisos()).toContain('sucesso|Estado: Colaborador.');
    expect(texto(el(f))).not.toContain('Carregando conversa');
    pedidoDetalhe().flush(detalhe({ estado: 'humano' }));
    expect(pedidosLista().length).toBe(1);
    await bombear(f);
    expect(texto(el(f).querySelector('app-selo-estado'))).toBe('Estado: Colaborador');
    // Spec 06: na conversa com o atendente, o botão em destaque "Devolver à IA" no lugar de "Passar para a IA".
    expect(rotulosDosBotoes(f)).toContain('Devolver à IA');
    f.destroy();
  });

  it('duplo clique manda um POST só', async () => {
    const f = await abrir();
    const b = botao(f, 'Silenciar');
    b.click();
    b.click();
    await bombear(f);
    expect(http.match((x) => x.method === 'POST').length).toBe(1);
    f.destroy();
  });

  it('404: aviso de erro com o detail, botões voltam e o estado na tela não muda', async () => {
    const f = await abrir();
    botao(f, 'Silenciar').click();
    await bombear(f);
    http
      .expectOne((x) => x.method === 'POST')
      .flush({ detail: 'Conversa não encontrada' }, { status: 404, statusText: 'Not Found' });
    await bombear(f);
    expect(avisos()).toContain('erro|Conversa não encontrada');
    expect(botao(f, 'Silenciar').disabled).toBe(false);
    expect(texto(el(f).querySelector('app-selo-estado'))).toBe('Estado: IA');
    expect(pedidosDetalhe().length).toBe(0);
    f.destroy();
  });

  it('422 (contato bloqueado): aviso com o detail', async () => {
    const f = await abrir();
    botao(f, 'Assumir conversa').click();
    await bombear(f);
    http
      .expectOne((x) => x.method === 'POST')
      .flush({ detail: 'Contato bloqueado: desbloqueie antes' }, { status: 422, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Contato bloqueado: desbloqueie antes');
    f.destroy();
  });

  it('422 com lista de validação do FastAPI vira texto legível', async () => {
    const f = await abrir();
    botao(f, 'Silenciar').click();
    await bombear(f);
    http.expectOne((x) => x.method === 'POST').flush(
      { detail: [{ loc: ['body', 'estado'], msg: "Input should be 'ia', 'humano' or 'silenciada'" }] },
      { status: 422, statusText: 'x' },
    );
    await bombear(f);
    expect(avisos()).toContain("erro|estado: Input should be 'ia', 'humano' or 'silenciada'");
    f.destroy();
  });

  it('500 sem corpo: aviso padrão com o HTTP', async () => {
    const f = await abrir();
    botao(f, 'Silenciar').click();
    await bombear(f);
    http.expectOne((x) => x.method === 'POST').flush(null, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Não foi possível mudar o estado. (HTTP 500)');
    f.destroy();
  });

  it('contato bloqueado: IA e atendente desabilitados com dica; bloqueio vira "Desbloquear contato"', async () => {
    const f = await abrir(detalhe({ estado: 'silenciada', bloqueado: true }));
    expect(texto(el(f))).toContain('Contato bloqueado');
    const ia = botao(f, 'Devolver à IA');
    const humano = botao(f, 'Assumir conversa');
    expect(ia.disabled).toBe(true);
    expect(humano.disabled).toBe(true);
    expect(ia.title).toBe('Desbloqueie o contato antes');
    expect(rotulosDosBotoes(f)).not.toContain('Silenciar');
    expect(rotulosDosBotoes(f)).toContain('Desbloquear contato');
    f.destroy();
  });

  it('bloqueado mas estado "humano" (dado inconsistente): só "Silenciar" fica habilitado', async () => {
    const f = await abrir(detalhe({ estado: 'humano', bloqueado: true }));
    expect(botao(f, 'Devolver à IA').disabled).toBe(true);
    expect(botao(f, 'Silenciar').disabled).toBe(false);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 detalhe: bloquear e desbloquear', () => {
  it('bloquear pergunta antes, com nome e número; cancelar não chama a API', async () => {
    const f = await abrir(detalhe({ nome: 'Ana 🌻' }));
    botao(f, 'Bloquear contato').click();
    await bombear(f);
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    const p = confirmacao.perguntas[0];
    expect(p.titulo).toBe('Bloquear contato');
    expect(p.mensagem).toContain('Ana 🌻');
    expect(p.mensagem).toContain('João - Vendas');
    confirmacao.responder(false);
    await bombear(f);
    http.expectNone((x) => x.method === 'POST');
    expect(botao(f, 'Bloquear contato').disabled).toBe(false);
    f.destroy();
  });

  it('sem nome, a confirmação usa o jid', async () => {
    const f = await abrir(detalhe({ nome: null }));
    botao(f, 'Bloquear contato').click();
    await bombear(f);
    expect(confirmacao.perguntas[0].mensagem).toContain('42 99999-0010');
    expect(confirmacao.perguntas[0].mensagem).not.toContain('null');
    f.destroy();
  });

  it('confirmar: POST no número da conversa com {jid, motivo:null}, aviso e recarga', async () => {
    const f = await abrir();
    botao(f, 'Bloquear contato').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'POST' && x.url === `${BASE}/numeros/2/bloqueios`);
    expect(r.request.body).toEqual({ jid: '5542999990010@s.whatsapp.net', motivo: null });
    r.flush({ numero_id: 2, jid: '5542999990010@s.whatsapp.net', motivo: null, criado_em: '2026-10-16T10:00:00' }, { status: 201, statusText: 'Created' });
    await bombear(f);
    expect(avisos()).toContain('sucesso|Contato bloqueado.');
    pedidoDetalhe().flush(detalhe({ estado: 'silenciada', bloqueado: true }));
    pedidosLista().forEach((x) => x.flush([]));
    await bombear(f);
    expect(rotulosDosBotoes(f)).toContain('Desbloquear contato');
    f.destroy();
  });

  it('erro 422 ao bloquear: aviso com o detail e botão volta', async () => {
    const f = await abrir();
    botao(f, 'Bloquear contato').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http
      .expectOne((x) => x.method === 'POST')
      .flush({ detail: 'jid inválido' }, { status: 422, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|jid inválido');
    expect(botao(f, 'Bloquear contato').disabled).toBe(false);
    f.destroy();
  });

  it('desbloquear: DELETE com o jid codificado (@lid com hífen) e aviso "fica com o colaborador"', async () => {
    const jid = '120363-abc_9@lid';
    const f = await abrir(detalhe({ jid, estado: 'silenciada', bloqueado: true }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    http.expectNone((x) => x.method === 'DELETE');
    confirmacao.responder(true);
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'DELETE');
    expect(r.request.url).toBe(`${BASE}/numeros/2/bloqueios/120363-abc_9%40lid`);
    r.flush({});
    await bombear(f);
    expect(avisos()).toContain('sucesso|Contato desbloqueado: a conversa fica com o colaborador.');
    f.destroy();
  });

  it('desbloquear com jid que tem "/" e "#" não escapa do caminho', async () => {
    const f = await abrir(detalhe({ jid: '../../conversas/1#x', bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'DELETE');
    expect(r.request.url).toBe(`${BASE}/numeros/2/bloqueios/..%2F..%2Fconversas%2F1%23x`);
    r.flush({});
    f.destroy();
  });

  it('erro ao desbloquear: aviso de erro, botão volta', async () => {
    const f = await abrir(detalhe({ bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http.expectOne((x) => x.method === 'DELETE').flush({ detail: 'Bloqueio não encontrado' }, { status: 404, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Bloqueio não encontrado');
    expect(botao(f, 'Desbloquear contato').disabled).toBe(false);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 detalhe: polling e troca de conversa', () => {
  it('a cada 10 s recarrega em silêncio; erro no polling mantém o detalhe', async () => {
    const f = await abrir();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    expect(texto(el(f))).not.toContain('Carregando conversa');
    pedidoDetalhe().flush({ detail: 'fora' }, { status: 503, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(itens(f).length).toBe(3);
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    pedidoDetalhe().flush(detalhe({ mensagens: [...detalhe().mensagens, msg(4, 'user', 'nova')] }));
    await bombear(f);
    expect(itens(f).length).toBe(4);
    f.destroy();
  });

  it('polling para ao destruir a tela', async () => {
    const f = await abrir();
    f.destroy();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS * 3);
    http.expectNone(() => true);
  });

  it('destruir com a carga pendente cancela o pedido', async () => {
    const f = await abrir(null);
    const r = pedidoDetalhe();
    f.destroy();
    expect(r.cancelled).toBe(true);
  });

  it('trocar de conversa: limpa a anterior, cancela o pedido velho e mostra só a nova', async () => {
    const f = await abrir();
    f.componentRef.setInput('id', 11);
    await bombear(f);
    expect(texto(el(f))).toContain('Carregando conversa');
    expect(texto(el(f))).not.toContain('Oi, quero um orçamento');
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, nome: 'Pedro', mensagens: [] }));
    await bombear(f);
    expect(texto(el(f).querySelector('h2'))).toBe('Pedro');
    f.destroy();
  });

  it('polling da conversa antiga em voo ao trocar de conversa não mostra a antiga', async () => {
    const f = await abrir();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    const velho = pedidoDetalhe(10);
    f.componentRef.setInput('id', 11);
    await bombear(f);
    if (!velho.cancelled) velho.flush(detalhe({ nome: 'Antiga' }));
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, nome: 'Nova' }));
    await bombear(f);
    expect(texto(el(f).querySelector('h2'))).toBe('Nova');
    f.destroy();
  });

  it('mudança de estado da conversa 10 que volta depois de abrir a 11 não mexe na 11', async () => {
    const f = await abrir();
    botao(f, 'Silenciar').click();
    await bombear(f);
    const post = http.expectOne((x) => x.method === 'POST');
    f.componentRef.setInput('id', 11);
    await bombear(f);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, nome: 'Pedro', estado: 'ia' }));
    await bombear(f);
    // Com o POST da 10 ainda em voo, os botões da 11 não deveriam ficar travados.
    expect(botao(f, 'Silenciar').disabled).toBe(false);
    post.flush(detalhe({ estado: 'silenciada' }));
    await bombear(f);
    http.match(() => true).forEach((x) => x.flush(x.request.url.endsWith('/11') ? detalhe({ conversa_id: 11, nome: 'Pedro' }) : []));
    await bombear(f);
    expect(texto(el(f).querySelector('h2'))).toBe('Pedro');
    expect(texto(el(f).querySelector('app-selo-estado'))).toBe('Estado: IA');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 detalhe: confirmação do desbloqueio e ações atrasadas', () => {
  async function trocarPara11(f: ComponentFixture<unknown>, extra: Partial<DetalheAtendimento> = {}): Promise<void> {
    f.componentRef.setInput('id', 11);
    await bombear(f);
    pedidoDetalhe(11).flush(detalhe({ conversa_id: 11, nome: 'Pedro', jid: '5542999990011@s.whatsapp.net', ...extra }));
    await bombear(f);
  }

  it('desbloquear pergunta antes (nome e número); cancelar não chama a API e o botão volta', async () => {
    const f = await abrir(detalhe({ nome: 'Ana 🌻', bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    const p = confirmacao.perguntas[0];
    expect(p.titulo).toBe('Desbloquear contato');
    expect(p.mensagem).toContain('Ana 🌻');
    expect(p.mensagem).toContain('João - Vendas');
    http.expectNone((x) => x.method === 'DELETE');
    confirmacao.responder(false);
    await bombear(f);
    http.expectNone((x) => x.method === 'DELETE');
    expect(botao(f, 'Desbloquear contato').disabled).toBe(false);
    expect(avisos()).toEqual([]);
    f.destroy();
  });

  it('desbloquear sem nome: a confirmação usa o jid, sem "null"', async () => {
    const f = await abrir(detalhe({ nome: null, bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    expect(confirmacao.perguntas[0].mensagem).toContain('42 99999-0010');
    expect(confirmacao.perguntas[0].mensagem).not.toContain('null');
    f.destroy();
  });

  it('confirmação de desbloqueio da 10 respondida depois de abrir a 11 é descartada', async () => {
    const f = await abrir(detalhe({ bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    await trocarPara11(f, { bloqueado: true, estado: 'silenciada' });
    confirmacao.responder(true);
    await bombear(f);
    http.expectNone((x) => x.method === 'DELETE');
    expect(botao(f, 'Desbloquear contato').disabled).toBe(false);
    f.destroy();
  });

  it('confirmação de bloqueio da 10 respondida depois de abrir a 11 é descartada', async () => {
    const f = await abrir();
    botao(f, 'Bloquear contato').click();
    await bombear(f);
    await trocarPara11(f);
    confirmacao.responder(true);
    await bombear(f);
    http.expectNone((x) => x.method === 'POST');
    f.destroy();
  });

  it('confirmação respondida depois de ir à 11 e voltar à 10 também é descartada', async () => {
    const f = await abrir(detalhe({ bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    await trocarPara11(f);
    f.componentRef.setInput('id', 10);
    await bombear(f);
    pedidoDetalhe(10).flush(detalhe({ bloqueado: true, estado: 'silenciada' }));
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http.expectNone((x) => x.method === 'DELETE');
    f.destroy();
  });

  it('confirmação respondida depois de destruir a tela é descartada', async () => {
    const f = await abrir(detalhe({ bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    f.destroy();
    confirmacao.responder(true);
    await new Promise((r) => setTimeout(r, 0));
    http.expectNone((x) => x.method === 'DELETE');
  });

  it('DELETE da 10 que volta depois de abrir a 11: aviso com o nome da 10, sem recarregar a 10 nem travar a 11', async () => {
    const f = await abrir(detalhe({ nome: 'Maria 🌸', bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const del = http.expectOne((x) => x.method === 'DELETE');
    await trocarPara11(f);
    expect(botao(f, 'Silenciar').disabled).toBe(false);
    del.flush({});
    await bombear(f);
    expect(avisos()).toContain('sucesso|Maria 🌸: Contato desbloqueado: a conversa fica com o colaborador.');
    expect(pedidosDetalhe(10).length).toBe(0);
    expect(texto(el(f).querySelector('h2'))).toBe('Pedro');
    expect(botao(f, 'Silenciar').disabled).toBe(false);
    f.destroy();
  });

  it('DELETE da 10 (sem nome) que falha depois de abrir a 11: erro com o jid na frente do detail', async () => {
    const f = await abrir(detalhe({ nome: null, bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const del = http.expectOne((x) => x.method === 'DELETE');
    await trocarPara11(f);
    del.flush({ detail: 'Bloqueio não encontrado' }, { status: 404, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|42 99999-0010: Bloqueio não encontrado');
    f.destroy();
  });

  it('mudança de estado da 10 que volta depois de abrir a 11: aviso com o nome da 10', async () => {
    const f = await abrir();
    botao(f, 'Silenciar').click();
    await bombear(f);
    const post = http.expectOne((x) => x.method === 'POST');
    await trocarPara11(f);
    post.flush(detalhe({ estado: 'silenciada' }));
    await bombear(f);
    expect(avisos()).toContain('sucesso|Maria: Estado: Silenciada.');
    expect(pedidosDetalhe(10).length).toBe(0);
    f.destroy();
  });

  it('erro na mudança de estado da 10 depois de abrir a 11: erro com prefixo', async () => {
    const f = await abrir();
    botao(f, 'Silenciar').click();
    await bombear(f);
    const post = http.expectOne((x) => x.method === 'POST');
    await trocarPara11(f);
    post.flush(null, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Maria: Não foi possível mudar o estado. (HTTP 500)');
    f.destroy();
  });

  it('ação que volta depois de destruir a tela: aviso com prefixo e nenhum GET do detalhe', async () => {
    const f = await abrir(detalhe({ bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const del = http.expectOne((x) => x.method === 'DELETE');
    f.destroy();
    del.flush({});
    await new Promise((r) => setTimeout(r, 0));
    expect(avisos()).toContain('sucesso|Maria: Contato desbloqueado: a conversa fica com o colaborador.');
    expect(pedidosDetalhe(10).length).toBe(0);
  });

  it('ação na mesma conversa (sem troca): aviso sem prefixo', async () => {
    const f = await abrir(detalhe({ bloqueado: true, estado: 'silenciada' }));
    botao(f, 'Desbloquear contato').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http.expectOne((x) => x.method === 'DELETE').flush({});
    await bombear(f);
    expect(avisos()).toEqual(['sucesso|Contato desbloqueado: a conversa fica com o colaborador.']);
    f.destroy();
  });
});
