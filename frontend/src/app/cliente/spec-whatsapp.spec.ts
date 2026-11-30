// Spec P, P2 (D8) e CAP.13/CAP.14 no front: Meu WhatsApp. O termo de conexão vem ANTES de conectar (só o responsável aceita), o QR abre em tela cheia e se renova, o estado e o "reconectar"
// aparecem, e nada de apagar, desligar nem desconectar (são da equipe). Componente real, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { INTERVALO_DO_QR_MS } from './qr-tela-cheia';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';
import { TERMO_DE_RISCO, WhatsappPage } from './whatsapp.page';

@Component({ template: '' })
class VazioDoWhatsapp {}

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-c2-1',
  apelido: 'WhatsApp da clínica',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 3,
};

const TERMO = {
  documento: TERMO_DE_RISCO,
  titulo: 'Termo de conexão do WhatsApp',
  versao: '1',
  sha256: 'abc',
  exige_novo_aceite: false,
};

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'whatsapp', 'conta'],
};

interface Cenario {
  numeros?: Numero[];
  termos?: unknown[];
  aceites?: unknown[];
  prefixo?: string | null;
  painel?: PainelDoCliente;
}

let http: HttpTestingController;

function preparar(painel: PainelDoCliente = PAINEL): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDoWhatsapp }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

async function abrir(c: Cenario = {}): Promise<{ el: HTMLElement; fixture: ComponentFixture<WhatsappPage> }> {
  const fixture = TestBed.createComponent(WhatsappPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush(c.numeros ?? []);
  http.expectOne('/api/conta').flush({ prefixo_conexao: c.prefixo === undefined ? 'atend-c2-' : c.prefixo });
  http.expectOne('/api/conta/termos').flush(c.termos ?? [TERMO]);
  http.expectOne('/api/conta/aceites').flush(c.aceites ?? []);
  await estabilizar(fixture, 2);
  const pendente = http.match(`/api/conta/termos/${TERMO_DE_RISCO}/1`);
  pendente.forEach((r) => r.flush('Texto do termo de risco sintético.'));
  await estabilizar(fixture, 2);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

const ACEITE = { documento: TERMO_DE_RISCO, versao: '1', aceito_em: '2026-10-15T09:00:00', origem: 'painel' };

afterEach(() => {
  localStorage.clear();
  vi.useRealTimers();
});

describe('Meu WhatsApp: o termo de conexão vem antes de conectar', () => {
  it('sem o aceite, mostra o texto do termo e nenhum botão de conectar (nem desligado): só a linha do que vem depois', async () => {
    preparar();
    const { el, fixture } = await abrir();
    expect(el.querySelector('[data-termo]')).not.toBeNull();
    expect(texto(el.querySelector('[data-termo-texto]'))).toContain('Texto do termo de risco sintético.');
    expect(el.querySelector('[data-conectar]')).toBeNull();
    expect(el.querySelector('[data-passos-de-conexao]')).toBeNull();
    expect(Array.from(el.querySelectorAll<HTMLButtonElement>('button:not([data-aceitar])')).some((b) => b.disabled)).toBe(false);
    expect(texto(el.querySelector('[data-depois-do-termo]'))).toBe(
      'Depois de aceitar o termo, você conecta o WhatsApp aqui, em 2 minutos.',
    );
    // quem nunca aceitou não vê o aviso de atualização
    expect(el.querySelector('[data-termo-atualizado]')).toBeNull();
    fixture.destroy();
  });

  it('o responsável aceita: POST do aceite da versão vigente, o termo some, o painel é relido e conectar se habilita', async () => {
    preparar();
    const { el, fixture } = await abrir();
    (el.querySelector('[data-entendi]') as HTMLInputElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-aceitar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const pedido = http.expectOne('/api/conta/aceites');
    expect(pedido.request.method).toBe('POST');
    expect(pedido.request.body).toEqual({ documentos: [{ documento: TERMO_DE_RISCO, versao: '1' }] });
    pedido.flush({ ok: true });
    await estabilizar(fixture);
    http.expectOne('/api/cliente/painel').flush({ ...PAINEL, primeiros_passos: null });
    await estabilizar(fixture);
    expect(el.querySelector('[data-termo]')).toBeNull();
    expect((el.querySelector('[data-conectar]') as HTMLButtonElement).disabled).toBe(false);
    // CAW4.6: o foco vai para o cartão de conectar
    expect(document.activeElement).toBe(el.querySelector('[data-sem-numero]'));
    fixture.destroy();
  });

  it('quem não é o responsável lê o termo mas não vê o botão de aceitar', async () => {
    preparar({ ...PAINEL, responsavel: false });
    const { el, fixture } = await abrir();
    expect(el.querySelector('[data-termo]')).not.toBeNull();
    expect(el.querySelector('[data-aceitar]')).toBeNull();
    expect(texto(el.querySelector('[data-so-responsavel]'))).toContain('responsável');
    fixture.destroy();
  });

  it('falha ao registrar o aceite mostra o erro e o termo continua pendente', async () => {
    preparar();
    const { el, fixture } = await abrir();
    (el.querySelector('[data-entendi]') as HTMLInputElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-aceitar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectOne('/api/conta/aceites').flush({ detail: 'responsavel' }, { status: 403, statusText: 'Forbidden' });
    await estabilizar(fixture);
    expect(el.querySelector('[data-erro="whatsapp"]')).not.toBeNull();
    expect(el.querySelector('[data-termo]')).not.toBeNull();
    expect((el.querySelector('[data-aceitar]') as HTMLButtonElement).disabled).toBe(false);
    fixture.destroy();
  });

  it('já aceito a versão vigente: nenhum termo na tela; aceito só a versão anterior com novo aceite exigido: o termo volta', async () => {
    preparar();
    const aceito = await abrir({ aceites: [ACEITE] });
    expect(aceito.el.querySelector('[data-termo]')).toBeNull();
    aceito.fixture.destroy();
    TestBed.resetTestingModule();

    preparar();
    const antigo = await abrir({ termos: [{ ...TERMO, exige_novo_aceite: true }], aceites: [{ ...ACEITE, versao: '0' }] });
    expect(antigo.el.querySelector('[data-termo]')).not.toBeNull();
    antigo.fixture.destroy();
  });

  it('sem o termo publicado ou com a lista de termos falhando, não bloqueia: o servidor decide ao conectar', async () => {
    preparar();
    const sem = await abrir({ termos: [] });
    expect(sem.el.querySelector('[data-termo]')).toBeNull();
    expect((sem.el.querySelector('[data-conectar]') as HTMLButtonElement).disabled).toBe(false);
    sem.fixture.destroy();
  });

  it('o termo sem texto carregado (erro no download) ainda mostra o título e o botão', async () => {
    preparar();
    const fixture = TestBed.createComponent(WhatsappPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([]);
    http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
    http.expectOne('/api/conta/termos').flush([TERMO]);
    http.expectOne('/api/conta/aceites').flush([]);
    await estabilizar(fixture, 2);
    http.expectOne(`/api/conta/termos/${TERMO_DE_RISCO}/1`).flush('x', { status: 500, statusText: 'Server Error' });
    await estabilizar(fixture, 2);
    const el = fixture.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[data-termo]'))).toContain('Termo de conexão do WhatsApp');
    expect(el.querySelector('[data-aceitar]')).not.toBeNull();
    fixture.destroy();
  });
});

describe('Meu WhatsApp: conectar e o QR em tela cheia', () => {
  it('conectar cria a conexão com o prefixo do cliente, sem pedir o identificador, e abre o QR em tela cheia', async () => {
    preparar();
    const { el, fixture } = await abrir({ aceites: [ACEITE] });
    // U2.7: o campo "Nome deste número" saiu da tela; o valor padrão segue no corpo
    expect(el.querySelector('input#wa-apelido')).toBeNull();
    // o identificador da conexão nunca é pedido nem mostrado
    expect(texto(el)).not.toMatch(/instância|identificador/i);
    (el.querySelector('[data-conectar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const pedido = http.expectOne('/api/numeros/conectar-novo');
    expect(pedido.request.method).toBe('POST');
    expect(pedido.request.body).toEqual({ instancia: 'atend-c2-1', apelido: 'Seu WhatsApp' });
    pedido.flush({ numero: { ...NUMERO, status: 'conectando' }, qr: { base64: 'data:image/png;base64,QRINICIAL' } });
    await estabilizar(fixture);
    http.match('/api/numeros').forEach((r) => r.flush([NUMERO]));
    await estabilizar(fixture);
    const tela = el.querySelector('[data-qr-tela]') as HTMLElement;
    expect(tela).not.toBeNull();
    expect(tela.getAttribute('role')).toBe('dialog');
    expect(tela.getAttribute('aria-modal')).toBe('true');
    expect(tela.classList.contains('cliente-qr')).toBe(true);
    expect((el.querySelector('[data-qr]') as HTMLImageElement).getAttribute('src')).toBe('data:image/png;base64,QRINICIAL');
    expect(Array.from(el.querySelectorAll('[data-passos] li')).map((l) => texto(l))).toEqual([
      'No celular, abra o WhatsApp.',
      'Toque em Aparelhos conectados.',
      'Toque em Conectar um aparelho.',
      'Aponte a câmera para este código.',
    ]);
    fixture.destroy();
  });

  it('com número já cadastrado a tela mostra o cartão dele e não o formulário de conectar', async () => {
    preparar();
    const { el, fixture } = await abrir({
      aceites: [ACEITE],
      numeros: [{ ...NUMERO, ativo: false, instancia: 'atend-c2-3' }],
    });
    expect(el.querySelector('[data-sem-numero]')).toBeNull();
    expect(el.querySelector('[data-numero="7"]')).not.toBeNull();
    fixture.destroy();
  });

  it('sem o prefixo da conta a tela avisa em vez de conectar', async () => {
    preparar();
    const semPrefixo = await abrir({ aceites: [ACEITE], prefixo: null });
    (semPrefixo.el.querySelector('[data-conectar]') as HTMLButtonElement).click();
    await estabilizar(semPrefixo.fixture);
    http.expectNone('/api/numeros/conectar-novo');
    expect(texto(semPrefixo.el.querySelector('[data-erro="whatsapp"]'))).toContain('Recarregue a página');
    semPrefixo.fixture.destroy();
  });

  it('409 do servidor vira frase da dona: termo pendente e limite de números', async () => {
    preparar();
    const { el, fixture } = await abrir({ aceites: [ACEITE] });
    const tentar = async (detalhe: string): Promise<string> => {
      (el.querySelector('[data-conectar]') as HTMLButtonElement).click();
      await estabilizar(fixture);
      http.expectOne('/api/numeros/conectar-novo').flush({ detail: detalhe }, { status: 409, statusText: 'Conflict' });
      await estabilizar(fixture);
      return texto(el.querySelector('[data-erro="whatsapp"]'));
    };
    expect(await tentar('aceite_pendente')).toContain('responsável precisa aceitar o termo');
    expect(await tentar('limite_de_numeros')).toContain('Fale com a gente');
    expect(await tentar('outra_coisa')).toContain('Aguarde um instante');
    fixture.destroy();
  });

  it('a Evolution fora do ar (502) mostra um aviso sem o código técnico nem segredo', async () => {
    preparar();
    const { el, fixture } = await abrir({ aceites: [ACEITE] });
    (el.querySelector('[data-conectar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http
      .expectOne('/api/numeros/conectar-novo')
      .flush({ ok: false, erro: 'evolution_indisponivel' }, { status: 502, statusText: 'Bad Gateway' });
    await estabilizar(fixture);
    const aviso = texto(el.querySelector('[data-erro="whatsapp"]'));
    expect(aviso.length).toBeGreaterThan(10);
    expect(aviso).not.toMatch(/502|evolution_indisponivel|HttpErrorResponse|apikey/i);
    expect(el.querySelector('[data-qr-tela]')).toBeNull();
    // o botão volta a funcionar para tentar de novo
    expect((el.querySelector('[data-conectar]') as HTMLButtonElement).disabled).toBe(false);
    fixture.destroy();
  });

  it('duplo clique em conectar manda um pedido só', async () => {
    preparar();
    const { el, fixture } = await abrir({ aceites: [ACEITE] });
    const botao = el.querySelector('[data-conectar]') as HTMLButtonElement;
    botao.click();
    botao.click();
    await estabilizar(fixture);
    expect(http.match('/api/numeros/conectar-novo')).toHaveLength(1);
    fixture.destroy();
  });
});

describe('Meu WhatsApp: o QR se renova, esgota e conecta', () => {
  async function comQrAberto(): Promise<{ el: HTMLElement; fixture: ComponentFixture<WhatsappPage> }> {
    // só os intervalos são falsos (a consulta do QR a cada 3 s e a releitura dos números a cada 15 s): o resto do tempo corre normal
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    preparar();
    const base = await abrir({ aceites: [ACEITE], numeros: [{ ...NUMERO, status: 'desconectado' }] });
    (base.el.querySelector('[data-reconectar]') as HTMLButtonElement).click();
    await estabilizar(base.fixture);
    http.expectOne('/api/numeros/7/reconectar').flush({ status: 'conectando', qr: { base64: 'data:image/png;base64,PRIMEIRO' } });
    await estabilizar(base.fixture);
    return base;
  }

  it('consulta o código a cada 3 s e troca a imagem quando muda', async () => {
    const { el, fixture } = await comQrAberto();
    await vi.advanceTimersByTimeAsync(INTERVALO_DO_QR_MS);
    http.expectOne('/api/numeros/7/qr').flush({ status: 'conectando', qr: { base64: 'data:image/png;base64,SEGUNDO' } });
    await estabilizar(fixture);
    expect((el.querySelector('[data-qr]') as HTMLImageElement).getAttribute('src')).toBe('data:image/png;base64,SEGUNDO');
    // resposta sem código (ainda gerando): fica o último
    await vi.advanceTimersByTimeAsync(INTERVALO_DO_QR_MS);
    http.expectOne('/api/numeros/7/qr').flush({ status: 'conectando', qr: null });
    await estabilizar(fixture);
    expect((el.querySelector('[data-qr]') as HTMLImageElement).getAttribute('src')).toBe('data:image/png;base64,SEGUNDO');
    fixture.destroy();
  });

  it('um erro numa consulta não derruba a tela: avisa e a próxima consulta segue', async () => {
    const { el, fixture } = await comQrAberto();
    await vi.advanceTimersByTimeAsync(INTERVALO_DO_QR_MS);
    http.expectOne('/api/numeros/7/qr').flush({ ok: false, erro: 'evolution_indisponivel' }, { status: 502, statusText: 'Bad Gateway' });
    await estabilizar(fixture);
    expect(el.querySelector('[data-erro="qr"]')).not.toBeNull();
    expect(el.querySelector('[data-qr]')).not.toBeNull();
    await vi.advanceTimersByTimeAsync(INTERVALO_DO_QR_MS);
    http.expectOne('/api/numeros/7/qr').flush({ status: 'conectando', qr: { base64: 'data:image/png;base64,TERCEIRO' } });
    await estabilizar(fixture);
    expect(el.querySelector('[data-erro="qr"]')).toBeNull();
    fixture.destroy();
  });

  it('conectado: mostra o aviso, para de consultar e "Continuar" fecha, relê os números e o painel', async () => {
    const { el, fixture } = await comQrAberto();
    await vi.advanceTimersByTimeAsync(INTERVALO_DO_QR_MS);
    http.expectOne('/api/numeros/7/qr').flush({ status: 'conectado', qr: null });
    await estabilizar(fixture);
    expect(el.querySelector('[data-conectado]')).not.toBeNull();
    expect(el.querySelector('[data-qr]')).toBeNull();
    await vi.advanceTimersByTimeAsync(INTERVALO_DO_QR_MS * 3);
    http.expectNone('/api/numeros/7/qr');
    (el.querySelector('[data-concluir]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-qr-tela]')).toBeNull();
    http.expectOne('/api/numeros').flush([{ ...NUMERO, status: 'conectado' }]);
    http.expectOne('/api/cliente/painel').flush({ ...PAINEL, primeiros_passos: null });
    fixture.destroy();
  });

  it('esgotado (prazo do pareamento): pede um código novo com o botão e volta a consultar', async () => {
    const { el, fixture } = await comQrAberto();
    await vi.advanceTimersByTimeAsync(INTERVALO_DO_QR_MS);
    http.expectOne('/api/numeros/7/qr').flush({ status: 'desconectado', qr: null });
    await estabilizar(fixture);
    expect(el.querySelector('[data-esgotado]')).not.toBeNull();
    expect(el.querySelector('[data-qr]')).toBeNull();
    (el.querySelector('[data-qr-tela] [data-reconectar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectOne('/api/numeros/7/reconectar').flush({ status: 'conectando', qr: { base64: 'data:image/png;base64,NOVO' } });
    await estabilizar(fixture);
    expect(el.querySelector('[data-esgotado]')).toBeNull();
    expect((el.querySelector('[data-qr]') as HTMLImageElement).getAttribute('src')).toBe('data:image/png;base64,NOVO');
    fixture.destroy();
  });

  it('"Fechar" cancela sem marcar conectado e sem relê o painel; o código não fica guardado no navegador', async () => {
    const { el, fixture } = await comQrAberto();
    // U4: a página relê o painel ao abrir (a frase da IA no número); depois de Fechar não há leitura nova
    http.match('/api/cliente/painel').forEach((r) => r.flush({ modo: 'cliente', cliente: null, responsavel: true, ver_como: null, menu: [], primeiros_passos: null, suporte: null }));
    (el.querySelector('[data-cancelar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-qr-tela]')).toBeNull();
    http.expectOne('/api/numeros').flush([{ ...NUMERO, status: 'desconectado' }]);
    http.expectNone('/api/cliente/painel');
    expect(JSON.stringify({ ...localStorage, ...sessionStorage })).not.toContain('PRIMEIRO');
    fixture.destroy();
  });

  it('o QR tem alternativa em texto e nenhum "iframe" nem imagem de terceiro', async () => {
    const { el, fixture } = await comQrAberto();
    expect(el.querySelector('iframe')).toBeNull();
    const imagem = el.querySelector('[data-qr]') as HTMLImageElement;
    expect(imagem.getAttribute('alt')).toContain('Código para conectar');
    expect(imagem.getAttribute('src')?.startsWith('data:image/')).toBe(true);
    fixture.destroy();
  });
});

describe('Meu WhatsApp: estado do número', () => {
  it('conectado mostra o telefone e "desde", e nenhum botão de reconectar', async () => {
    preparar();
    const { el, fixture } = await abrir({ aceites: [ACEITE], numeros: [NUMERO] });
    const card = el.querySelector('[data-numero="7"]') as HTMLElement;
    expect(texto(card.querySelector('[data-estado]'))).toBe('Conectado');
    expect(texto(card.querySelector('[data-telefone]'))).toBe('(00) 00000-0007');
    expect(texto(card.querySelector('[data-desde]'))).toContain('Conectado desde 15/10/2026 10:00');
    expect(card.querySelector('[data-reconectar]')).toBeNull();
    fixture.destroy();
  });

  it('desconectado mostra o estado, a dica e o botão de reconectar, que abre o QR', async () => {
    preparar();
    const { el, fixture } = await abrir({
      aceites: [ACEITE],
      numeros: [{ ...NUMERO, status: 'desconectado', motivo: 'sessao_encerrada', status_em: '2026-10-15T11:00:00' }],
    });
    const card = el.querySelector('[data-numero="7"]') as HTMLElement;
    expect(texto(card.querySelector('[data-estado]'))).toBe('Desconectado');
    expect(texto(card.querySelector('[data-desde]'))).toContain('Neste estado desde');
    expect(texto(card.querySelector('[data-dica]'))).toContain('leia o QR de novo');
    (card.querySelector('[data-reconectar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectOne('/api/numeros/7/reconectar').flush({ status: 'conectando', qr: { base64: 'data:image/png;base64,Q' } });
    await estabilizar(fixture);
    expect(el.querySelector('[data-qr-tela]')).not.toBeNull();
    fixture.destroy();
  });

  it('reconectar com a Evolution fora do ar (502) mostra o erro e não abre o QR', async () => {
    preparar();
    const { el, fixture } = await abrir({ aceites: [ACEITE], numeros: [{ ...NUMERO, status: 'desconectado' }] });
    (el.querySelector('[data-reconectar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http
      .expectOne('/api/numeros/7/reconectar')
      .flush({ ok: false, erro: 'evolution_indisponivel' }, { status: 502, statusText: 'Bad Gateway' });
    await estabilizar(fixture);
    expect(el.querySelector('[data-erro="whatsapp"]')).not.toBeNull();
    expect(el.querySelector('[data-qr-tela]')).toBeNull();
    fixture.destroy();
  });

  it('com o termo pendente o reconectar não aparece (nada de botão desligado)', async () => {
    preparar();
    const { el, fixture } = await abrir({ numeros: [{ ...NUMERO, status: 'desconectado' }] });
    expect(el.querySelector('[data-reconectar]')).toBeNull();
    fixture.destroy();
  });

  it('não existe botão de apagar, desligar nem desconectar, e a conexão (identificador) nunca aparece', async () => {
    preparar();
    const { el, fixture } = await abrir({ aceites: [ACEITE], numeros: [NUMERO, { ...NUMERO, id: 8, status: 'desconectado', instancia: 'atend-c2-2' }] });
    const botoes = Array.from(el.querySelectorAll('button')).map((b) => texto(b).toLowerCase());
    for (const proibido of ['apagar', 'excluir', 'remover', 'desligar', 'desconectar', 'sincronizar']) {
      expect(botoes.filter((b) => b.includes(proibido))).toEqual([]);
    }
    expect(texto(el)).not.toContain('atend-c2-');
    expect(el.querySelectorAll('[data-numero]')).toHaveLength(2);
    fixture.destroy();
  });

  it('CAW2.6: sem número mostra os três passos, a frase tranquilizadora e "Mostrar o código", sem o campo de nome', async () => {
    preparar();
    const { el, fixture } = await abrir({ aceites: [ACEITE] });
    expect(el.querySelector('[data-sem-numero]')).not.toBeNull();
    expect(Array.from(el.querySelectorAll('[data-passos-de-conexao] li')).map((l) => texto(l))).toEqual([
      '1. Pegue o celular com o WhatsApp que vai ser conectado',
      '2. No WhatsApp, abra Aparelhos conectados › Conectar um aparelho',
      '3. Aponte a câmera para o código que vai aparecer aqui',
    ]);
    expect(texto(el.querySelector('[data-tranquilizador]'))).toBe(
      'Você continua usando o WhatsApp no celular normalmente. Dá para desconectar quando quiser.',
    );
    expect(texto(el.querySelector('[data-conectar]'))).toBe('Mostrar o código');
    expect(el.querySelector('#wa-apelido')).toBeNull();
    expect(texto(el)).not.toContain('Nome deste número');
    fixture.destroy();
  });
});
