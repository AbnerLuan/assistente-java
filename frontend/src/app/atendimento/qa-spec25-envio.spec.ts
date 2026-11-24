// QA da spec 25 (painel), CA25.14: caixa de envio (permissão, contador, Ctrl+Enter, cada status HTTP, chave
// renovada ao editar e mantida ao repetir), "Ver imagem" (blob, erro e nova tentativa, revogação ao sair e no
// limite de 20), tag "pelo painel" e a origem "mensagem pelo painel". API simulada (HttpTestingController);
// só o setInterval é falso. Dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { DetalheAtendimento, Eu, MensagemAtendimento } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { Avisos } from '../shared/avisos';
import { AtendimentoConversaPage, MAXIMO_IMAGENS_ABERTAS } from './atendimento-conversa.page';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento';
const JID = '5511900000025@example.com';
const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

let http: HttpTestingController;
let criadas: string[];
let revogadas: string[];

function msg(id: number, papel: MensagemAtendimento['papel'], texto: string, extra: Partial<MensagemAtendimento> = {}): MensagemAtendimento {
  return { id, papel, tipo: 'texto', texto, autor_nome: null, criado_em: `2026-10-16T09:${String(id % 60).padStart(2, '0')}:00`, ...extra };
}

function detalhe(extra: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 10,
    numero_id: 2,
    numero_apelido: 'Loja Centro',
    jid: JID,
    nome: 'Maria Exemplo',
    estado: 'ia',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:03:00',
    bloqueado: false,
    ultima_mensagem: 'oi',
    mensagens: [msg(1, 'user', 'Oi'), msg(2, 'atendente', 'Bom dia!')],
    eventos: [],
    pedidos: [],
    ...extra,
  };
}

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

function detalheReq(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/10`);
}

async function abrir(d: DetalheAtendimento = detalhe()): Promise<ComponentFixture<AtendimentoConversaPage>> {
  const f = TestBed.createComponent(AtendimentoConversaPage);
  f.componentRef.setInput('id', 10);
  await bombear(f);
  detalheReq().flush(d);
  await bombear(f);
  return f;
}

function comoEu(permissoes: Eu['permissoes'] | null): void {
  TestBed.inject(EuService).eu.set(
    permissoes === null
      ? { tipo: 'master', id: null, login: null, nome: 'Admin', trocar_senha: false, permissoes: {} }
      : { tipo: 'usuario', id: 7, login: 'maria.e', nome: 'Maria Exemplo', trocar_senha: false, permissoes },
  );
}

function caixa(f: ComponentFixture<unknown>): HTMLTextAreaElement | null {
  return el(f).querySelector<HTMLTextAreaElement>('textarea#atendimento-envio-texto');
}

async function digitar(f: ComponentFixture<unknown>, valor: string): Promise<void> {
  const c = caixa(f)!;
  c.value = valor;
  c.dispatchEvent(new Event('input'));
  await bombear(f, 1);
}

function botaoEnviar(f: ComponentFixture<unknown>): HTMLButtonElement {
  return el(f).querySelector<HTMLButtonElement>('form button[type="submit"]')!;
}

function postEnvio(): TestRequest[] {
  return http.match((r) => r.method === 'POST' && r.url === `${BASE}/conversas/10/mensagens`);
}

function feedback(f: ComponentFixture<unknown>): string {
  return texto(el(f).querySelector('[data-envio-feedback]'));
}

function resposta(estado: 'enviado' | 'incerto', chave: string) {
  return { chave, estado, mensagem: null };
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  criadas = [];
  revogadas = [];
  let n = 0;
  Object.defineProperty(URL, 'createObjectURL', {
    configurable: true,
    writable: true,
    value: vi.fn(() => {
      const u = `blob:qa25/${++n}`;
      criadas.push(u);
      return u;
    }),
  });
  Object.defineProperty(URL, 'revokeObjectURL', {
    configurable: true,
    writable: true,
    value: vi.fn((u: string) => {
      revogadas.push(u);
    }),
  });
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('CA25.14 caixa de envio: permissão e aparência', () => {
  it('CA25.14 sem atendimento_envio a caixa não aparece (nem com editar nas conversas)', async () => {
    comoEu({ atendimento_conversas: 'editar' });
    const f = await abrir();
    expect(caixa(f)).toBeNull();
    expect(texto(el(f))).not.toContain('Enviar');
  });

  it('CA25.14 só com ver em atendimento_envio (nível inexistente) a caixa não aparece', async () => {
    comoEu({ atendimento_envio: 'ver' } as Eu['permissoes']);
    const f = await abrir();
    expect(caixa(f)).toBeNull();
  });

  it('CA25.14 com editar: rótulo "Mensagem", contador 0/10000, apoio e botão primário "Enviar" desabilitado', async () => {
    comoEu({ atendimento_conversas: 'ver', atendimento_envio: 'editar' });
    const f = await abrir();
    expect(caixa(f)).not.toBeNull();
    expect(texto(el(f).querySelector('label[for="atendimento-envio-texto"]'))).toBe('Mensagem');
    expect(texto(el(f).querySelector('#atendimento-envio-contador'))).toBe('0/10000');
    expect(texto(el(f).querySelector('#atendimento-envio-apoio'))).toContain('A mensagem sai pelo celular do número');
    expect(texto(botaoEnviar(f))).toBe('Enviar');
    expect(botaoEnviar(f).disabled).toBe(true);
    expect(botaoEnviar(f).className).toContain('otz-botao');
    expect(botaoEnviar(f).className).not.toContain('secundario');
  });

  it('CA25.14 o administrador (master) vê a caixa', async () => {
    comoEu(null);
    const f = await abrir();
    expect(caixa(f)).not.toBeNull();
  });

  it('CA25.14 contador acompanha o que se digita; vazio, só espaços e acima de 10000 mantêm o botão desabilitado', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'olá');
    expect(texto(el(f).querySelector('#atendimento-envio-contador'))).toBe('3/10000');
    expect(botaoEnviar(f).disabled).toBe(false);
    await digitar(f, '   \n\t ');
    expect(botaoEnviar(f).disabled).toBe(true);
    await digitar(f, 'a'.repeat(10000));
    expect(botaoEnviar(f).disabled).toBe(false);
    await digitar(f, 'a'.repeat(10001));
    expect(botaoEnviar(f).disabled).toBe(true);
    expect(el(f).querySelector('.otz-campo--invalido')).not.toBeNull();
    botaoEnviar(f).click();
    await bombear(f);
    expect(postEnvio()).toHaveLength(0);
  });
});

describe('CA25.14 volta 2: contador por code point e texto digitado com cara de marcador', () => {
  const EMOJI = String.fromCodePoint(0x1f600);

  it('CA25.14 v2 emoji conta como 1: 10000 emojis habilitam, 10001 não, e o contador mostra code points', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, EMOJI.repeat(10000));
    expect(texto(el(f).querySelector('#atendimento-envio-contador'))).toBe('10000/10000');
    expect(botaoEnviar(f).disabled).toBe(false);
    await digitar(f, EMOJI.repeat(10001));
    expect(texto(el(f).querySelector('#atendimento-envio-contador'))).toBe('10001/10000');
    expect(botaoEnviar(f).disabled).toBe(true);
    expect(el(f).querySelector('.otz-campo--invalido')).not.toBeNull();
  });

  it('CA25.14 v2 emoji perto do limite sai no POST sem corte', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    const t = EMOJI.repeat(4000) + 'fim';
    await digitar(f, t);
    botaoEnviar(f).click();
    await bombear(f);
    const r = postEnvio();
    expect(r).toHaveLength(1);
    expect(r[0].request.body.texto).toBe(t);
    r[0].flush(resposta('enviado', r[0].request.body.chave), { status: 201, statusText: 'Created' });
    await bombear(f);
    http.match(() => true);
  });

  it('CA25.14 v2 atendente com texto "[imagem] oi" (tipo texto) não ganha botão nem "Imagem indisponível" e mostra o texto exato', async () => {
    const f = await abrir(
      detalhe({
        mensagens: [
          msg(1, 'atendente', '[imagem] oi', { imagem: false }),
          msg(2, 'atendente', '\\[áudio]\nlinha 2', { imagem: false }),
        ],
      }),
    );
    expect(el(f).querySelector('button[data-ver-imagem]')).toBeNull();
    expect(el(f).querySelector('[data-imagem-indisponivel]')).toBeNull();
    const t = texto(el(f));
    expect(t).toContain('[imagem] oi');
    expect(t).toContain('\\[áudio]');
  });

  it('CA25.14 v2 mídia real do atendente (tipo imagem, imagem true) mantém o botão', async () => {
    const f = await abrir(detalhe({ mensagens: [msg(7, 'atendente', 'foto', { tipo: 'imagem', imagem: true })] }));
    expect(el(f).querySelectorAll('button[data-ver-imagem]')).toHaveLength(1);
  });
});

describe('CA25.14 envio: atalhos, chave e estados', () => {
  it('CA25.14 Ctrl+Enter envia e Enter sozinho não envia', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'Oi, Maria');
    caixa(f)!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    await bombear(f);
    expect(postEnvio()).toHaveLength(0);
    caixa(f)!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true, bubbles: true }));
    await bombear(f);
    const reqs = postEnvio();
    expect(reqs).toHaveLength(1);
    expect(reqs[0].request.body.texto).toBe('Oi, Maria');
    expect(reqs[0].request.body.chave).toMatch(UUID_V4);
  });

  it('CA25.14 o texto sai sem as pontas em branco', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, '  oi  \n');
    botaoEnviar(f).click();
    await bombear(f);
    expect(postEnvio()[0].request.body.texto).toBe('oi');
  });

  it('CA25.14 enviando: botão desabilitado com "Enviando…" e duplo clique/Ctrl+Enter não duplica o POST', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'uma vez só');
    botaoEnviar(f).click();
    await bombear(f);
    expect(texto(botaoEnviar(f))).toBe('Enviando…');
    expect(botaoEnviar(f).disabled).toBe(true);
    botaoEnviar(f).click();
    caixa(f)!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true, bubbles: true }));
    await bombear(f);
    const reqs = postEnvio();
    expect(reqs).toHaveLength(1);
    reqs[0].flush(resposta('enviado', reqs[0].request.body.chave), { status: 201, statusText: 'Created' });
    await bombear(f);
  });

  it.each([201, 200])('CA25.14 %i: limpa a caixa, avisa e recarrega o histórico', async (status) => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'ok');
    botaoEnviar(f).click();
    await bombear(f);
    const r = postEnvio()[0];
    r.flush(resposta('enviado', r.request.body.chave), { status, statusText: 'OK' });
    await bombear(f);
    expect(caixa(f)!.value).toBe('');
    expect(texto(el(f).querySelector('#atendimento-envio-contador'))).toBe('0/10000');
    expect(feedback(f)).toBe('');
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('Mensagem enviada. A conversa passou para você'); // Spec 37 (D9): o detalhe está no estado IA
    // Recarregou a conversa (e a lista)
    expect(http.match((x) => x.method === 'GET' && x.url === `${BASE}/conversas/10`).length).toBe(1);
    http.match(() => true);
  });

  it('CA25.14 502: mensagem de erro, o texto fica e a MESMA chave é reutilizada na nova tentativa', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'tentando');
    botaoEnviar(f).click();
    await bombear(f);
    const primeira = postEnvio()[0];
    primeira.flush({ detail: 'nao_enviada' }, { status: 502, statusText: 'Bad Gateway' });
    await bombear(f);
    expect(feedback(f)).toBe('A mensagem não foi enviada. Tente de novo.');
    expect(caixa(f)!.value).toBe('tentando');
    expect(botaoEnviar(f).disabled).toBe(false);
    botaoEnviar(f).click();
    await bombear(f);
    const segunda = postEnvio()[0];
    expect(segunda.request.body.chave).toBe(primeira.request.body.chave);
    expect(segunda.request.body.texto).toBe('tentando');
    segunda.flush(resposta('enviado', segunda.request.body.chave), { status: 201, statusText: 'Created' });
    await bombear(f);
  });

  it('CA25.14 editar o texto renova a chave', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'primeiro');
    botaoEnviar(f).click();
    await bombear(f);
    const a = postEnvio()[0];
    a.flush({ detail: 'nao_enviada' }, { status: 502, statusText: 'Bad Gateway' });
    await bombear(f);
    await digitar(f, 'primeiro editado');
    botaoEnviar(f).click();
    await bombear(f);
    const b = postEnvio()[0];
    expect(b.request.body.chave).toMatch(UUID_V4);
    expect(b.request.body.chave).not.toBe(a.request.body.chave);
    b.flush(resposta('enviado', b.request.body.chave), { status: 201, statusText: 'Created' });
    await bombear(f);
  });

  it('CA25.14 depois de um envio com sucesso o próximo texto usa chave nova', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    const chaves: string[] = [];
    for (const t of ['um', 'um']) {
      await digitar(f, t);
      botaoEnviar(f).click();
      await bombear(f);
      const r = postEnvio()[0];
      chaves.push(r.request.body.chave);
      r.flush(resposta('enviado', r.request.body.chave), { status: 201, statusText: 'Created' });
      await bombear(f);
      http.match((x) => x.method === 'GET');
    }
    expect(chaves[0]).not.toBe(chaves[1]);
  });

  it('CA25.14 202: limpa a caixa e avisa para conferir no celular', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'incerto');
    botaoEnviar(f).click();
    await bombear(f);
    const r = postEnvio()[0];
    r.flush(resposta('incerto', r.request.body.chave), { status: 202, statusText: 'Accepted' });
    await bombear(f);
    expect(caixa(f)!.value).toBe('');
    expect(feedback(f)).toBe('Não foi possível confirmar o envio. Confira no celular antes de mandar de novo.');
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).not.toContain('Mensagem enviada.');
    http.match((x) => x.method === 'GET');
  });

  it.each([
    [409, 'conversa_ocupada', 'A conversa está ocupada. Tente de novo em alguns segundos.'],
    [409, 'numero_indisponivel', 'O número desta conversa está desconectado.'],
    [429, 'limite', 'Muitas mensagens seguidas. Espere um minuto.'],
  ])('CA25.14 %i %s: mensagem da decisão e o texto fica', async (status, detail, esperado) => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'fica');
    botaoEnviar(f).click();
    await bombear(f);
    postEnvio()[0].flush({ detail }, { status, statusText: 'Erro' });
    await bombear(f);
    expect(feedback(f)).toBe(esperado);
    expect(caixa(f)!.value).toBe('fica');
    expect(el(f).querySelector('[data-envio-feedback]')!.getAttribute('role')).toBe('alert');
  });

  it('CA25.14 o aviso de erro some ao editar o texto', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'x');
    botaoEnviar(f).click();
    await bombear(f);
    postEnvio()[0].flush({ detail: 'limite' }, { status: 429, statusText: 'Too Many' });
    await bombear(f);
    expect(feedback(f)).not.toBe('');
    await digitar(f, 'xy');
    expect(feedback(f)).toBe('');
  });

  it('CA25.14 erro de rede (status 0) e 500 não vazam o texto nem quebram a tela', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'segredo-qa-25');
    botaoEnviar(f).click();
    await bombear(f);
    postEnvio()[0].error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown' });
    await bombear(f);
    expect(botaoEnviar(f).disabled).toBe(false);
    expect(caixa(f)!.value).toBe('segredo-qa-25');
    expect(feedback(f)).not.toContain('segredo-qa-25');
    botaoEnviar(f).click();
    await bombear(f);
    postEnvio()[0].flush('boom', { status: 500, statusText: 'Server Error' });
    await bombear(f);
    expect(feedback(f)).not.toContain('segredo-qa-25');
    expect(botaoEnviar(f).disabled).toBe(false);
  });

  it('CA25.14 trocar de conversa com o envio no ar não destrava nem escreve na conversa nova', async () => {
    comoEu({ atendimento_envio: 'editar' });
    const f = await abrir();
    await digitar(f, 'da primeira');
    botaoEnviar(f).click();
    await bombear(f);
    const r = postEnvio()[0];
    f.componentRef.setInput('id', 11);
    await bombear(f);
    expect(caixa(f)?.value ?? '').toBe('');
    r.flush(resposta('enviado', r.request.body.chave), { status: 201, statusText: 'Created' });
    await bombear(f);
    expect(caixa(f)?.value ?? '').toBe('');
    http.match(() => true);
  });
});

describe('CA25.14 imagem: "Ver imagem"', () => {
  const imagemMsg = (id: number, extra: Partial<MensagemAtendimento> = {}) =>
    msg(id, 'user', 'legenda da foto', { tipo: 'imagem', imagem: true, ...extra });

  function verImagem(f: ComponentFixture<unknown>, i = 0): HTMLButtonElement {
    return el(f).querySelectorAll<HTMLButtonElement>('button[data-ver-imagem]')[i];
  }

  function reqImagem(id: number): TestRequest {
    return http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/10/mensagens/${id}/imagem`);
  }

  it('CA25.14 bolha com imagem: botão "Ver imagem"; clique busca o blob com responseType blob e mostra dentro da bolha com alt = legenda', async () => {
    const f = await abrir(detalhe({ mensagens: [imagemMsg(5)] }));
    expect(texto(verImagem(f))).toBe('Ver imagem');
    expect(verImagem(f).querySelector('.pi-image')).not.toBeNull();
    verImagem(f).click();
    await bombear(f);
    expect(texto(verImagem(f))).toBe('Carregando…');
    expect(verImagem(f).disabled).toBe(true);
    const r = reqImagem(5);
    expect(r.request.responseType).toBe('blob');
    r.flush(new Blob(['x'], { type: 'image/png' }));
    await bombear(f);
    const img = el(f).querySelector<HTMLImageElement>('img.bolha-mensagem__imagem')!;
    expect(img.getAttribute('src')).toBe(criadas[0]);
    expect(img.getAttribute('alt')).toBe('legenda da foto');
    expect(el(f).querySelector('button[data-ver-imagem]')).toBeNull();
  });

  it('CA25.14 sem legenda o alt é "Imagem recebida"', async () => {
    const f = await abrir(detalhe({ mensagens: [imagemMsg(5, { texto: '' })] }));
    verImagem(f).click();
    await bombear(f);
    reqImagem(5).flush(new Blob(['x'], { type: 'image/png' }));
    await bombear(f);
    expect(el(f).querySelector('img.bolha-mensagem__imagem')!.getAttribute('alt')).toBe('Imagem recebida');
  });

  it('CA25.14 erro: "Não foi possível carregar a imagem." com "Tentar de novo" e a nova tentativa funciona', async () => {
    const f = await abrir(detalhe({ mensagens: [imagemMsg(5)] }));
    verImagem(f).click();
    await bombear(f);
    reqImagem(5).flush(new Blob(), { status: 502, statusText: 'Bad Gateway' });
    await bombear(f);
    expect(texto(el(f).querySelector('[data-imagem-erro]'))).toBe('Não foi possível carregar a imagem.');
    expect(texto(verImagem(f))).toBe('Tentar de novo');
    expect(createdCount()).toBe(0);
    verImagem(f).click();
    await bombear(f);
    reqImagem(5).flush(new Blob(['x'], { type: 'image/jpeg' }));
    await bombear(f);
    expect(el(f).querySelector('img.bolha-mensagem__imagem')).not.toBeNull();
    expect(el(f).querySelector('[data-imagem-erro]')).toBeNull();
  });

  function createdCount(): number {
    return criadas.length;
  }

  it('CA25.14 clique duplo durante o carregamento faz um GET só', async () => {
    const f = await abrir(detalhe({ mensagens: [imagemMsg(5)] }));
    verImagem(f).click();
    verImagem(f).click();
    await bombear(f);
    reqImagem(5).flush(new Blob(['x'], { type: 'image/png' }));
    await bombear(f);
  });

  it('CA25.14 sem `imagem` no backend: "[imagem]" em texto, "Imagem indisponível" e nenhum botão', async () => {
    const f = await abrir(detalhe({ mensagens: [imagemMsg(5, { imagem: false })] }));
    expect(texto(el(f).querySelector('[data-imagem-indisponivel]'))).toBe('Imagem indisponível');
    expect(verImagem(f)).toBeUndefined();
    expect(texto(el(f).querySelector('.bolha-mensagem__texto'))).toContain('[imagem] legenda da foto');
    // E num backend antigo (campo ausente) também
    const g = await abrirOutro(detalhe({ mensagens: [msg(6, 'user', 'x', { tipo: 'imagem' })] }));
    expect(texto(el(g).querySelector('[data-imagem-indisponivel]'))).toBe('Imagem indisponível');
  });

  async function abrirOutro(d: DetalheAtendimento): Promise<ComponentFixture<AtendimentoConversaPage>> {
    const f = TestBed.createComponent(AtendimentoConversaPage);
    f.componentRef.setInput('id', 12);
    await bombear(f);
    http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/12`).flush({ ...d, conversa_id: 12 });
    await bombear(f);
    return f;
  }

  it('CA25.14 mensagem de texto comum não ganha botão', async () => {
    const f = await abrir();
    expect(verImagem(f)).toBeUndefined();
    expect(el(f).querySelector('[data-imagem-indisponivel]')).toBeNull();
  });

  it('CA25.14 o objectURL sobrevive ao recarregamento periódico e é revogado ao destruir a tela', async () => {
    const f = await abrir(detalhe({ mensagens: [imagemMsg(5)] }));
    verImagem(f).click();
    await bombear(f);
    reqImagem(5).flush(new Blob(['x'], { type: 'image/png' }));
    await bombear(f);
    vi.advanceTimersByTime(10_000);
    await bombear(f);
    detalheReq().flush(detalhe({ mensagens: [imagemMsg(5), msg(6, 'user', 'nova')] }));
    await bombear(f);
    expect(el(f).querySelector<HTMLImageElement>('img.bolha-mensagem__imagem')!.getAttribute('src')).toBe(criadas[0]);
    expect(revogadas).toEqual([]);
    f.destroy();
    expect(revogadas).toEqual([criadas[0]]);
  });

  it('CA25.14 trocar de conversa revoga as imagens abertas', async () => {
    const f = await abrir(detalhe({ mensagens: [imagemMsg(5)] }));
    verImagem(f).click();
    await bombear(f);
    reqImagem(5).flush(new Blob(['x'], { type: 'image/png' }));
    await bombear(f);
    f.componentRef.setInput('id', 11);
    await bombear(f);
    expect(revogadas).toEqual([criadas[0]]);
    http.match(() => true);
  });

  it(`CA25.14 no máximo ${MAXIMO_IMAGENS_ABERTAS} imagens abertas: a mais antiga é revogada e volta a "Ver imagem"`, async () => {
    const total = MAXIMO_IMAGENS_ABERTAS + 2;
    const mensagens = Array.from({ length: total }, (_, i) => imagemMsg(100 + i, { texto: `foto ${i}` }));
    const f = await abrir(detalhe({ mensagens }));
    for (let i = 0; i < total; i++) {
      const botoes = el(f).querySelectorAll<HTMLButtonElement>('button[data-ver-imagem]');
      const alvo = Array.from(botoes).find((b) => b.closest('li')!.textContent!.includes(`foto ${i}`))!;
      alvo.click();
      await bombear(f);
      reqImagem(100 + i).flush(new Blob(['x'], { type: 'image/png' }));
      await bombear(f);
    }
    expect(criadas).toHaveLength(total);
    expect(revogadas).toEqual([criadas[0], criadas[1]]);
    expect(el(f).querySelectorAll('img.bolha-mensagem__imagem')).toHaveLength(MAXIMO_IMAGENS_ABERTAS);
    expect(el(f).querySelectorAll('button[data-ver-imagem]')).toHaveLength(2);
  });

  it('CA25.14 resposta da imagem que chega depois de trocar de conversa não cria objectURL', async () => {
    const f = await abrir(detalhe({ mensagens: [imagemMsg(5)] }));
    verImagem(f).click();
    await bombear(f);
    const r = reqImagem(5);
    f.componentRef.setInput('id', 11);
    await bombear(f);
    r.flush(new Blob(['x'], { type: 'image/png' }));
    await bombear(f);
    expect(criadas).toEqual([]);
    http.match(() => true);
  });
});

describe('CA25.14 tag "pelo painel" e origem do evento', () => {
  it('CA25.14 mensagem com origem_envio "painel" mostra "Colaborador · pelo painel"; a outra do colaborador não', async () => {
    const f = await abrir(
      detalhe({
        mensagens: [msg(1, 'atendente', 'pelo celular'), msg(2, 'atendente', 'pelo painel', { origem_envio: 'painel' })],
      }),
    );
    const tags = Array.from(el(f).querySelectorAll('[data-autor]')).map(texto);
    expect(tags).toEqual(['Colaborador', 'Colaborador · pelo painel']);
  });

  it('CA25.14 mensagem da IA ou do cliente nunca leva "pelo painel", mesmo com origem_envio forjada', async () => {
    const f = await abrir(
      detalhe({ mensagens: [msg(1, 'user', 'oi', { origem_envio: 'painel' }), msg(2, 'assistant', 'ia', { origem_envio: 'painel' })] }),
    );
    expect(texto(el(f))).not.toContain('pelo painel');
  });

  it('CA25.14 evento de origem painel_mensagem aparece como "mensagem pelo painel"', async () => {
    const f = await abrir(
      detalhe({
        estado: 'humano',
        eventos: [
          { id: 1, tipo: 'estado_alterado', de: 'ia', para: 'humano', origem: 'painel_mensagem', dados: {}, criado_em: '2026-10-16T09:05:00' },
        ],
      }),
    );
    expect(texto(el(f))).toContain('(mensagem pelo painel)');
  });
});
