// Spec U5 lote 6 (U16 e U17): a conversa do cliente em formato de chat (cabeçalho, mensagens com rolagem própria que abrem na última, campo de resposta embaixo,
// opções recolhidas, rótulo de autor só quando muda quem fala, "O que aconteceu" com os dois últimos, confirmação com o nome) e a lista de conversas com busca,
// marca de não lida por pessoa, apelido do número com "Todos" e uma linha por conversa. Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ConversaAtendimento, DetalheAtendimento, Eu, MensagemAtendimento, Numero } from '../core/api';
import { EuService } from '../core/eu.service';
import { estabilizar, texto } from '../test/spec40';
import { BolhaMensagem } from '../atendimento/bolha/bolha-mensagem';
import { AtendimentoService } from '../atendimento/atendimento.service';
import { ConversaPage } from './conversa.page';
import { ConversasPage } from './conversas.page';
import { PAINEL_DE_OPERACAO, PainelDoClienteService } from './painel-do-cliente.service';

@Component({ template: '' })
class Vazio {}

const FUNCOES: Eu['permissoes'] = {
  atendimento_indicadores: 'ver',
  atendimento_conversas: 'editar',
  atendimento_envio: 'editar',
  atendimento_fila: 'ver',
  atendimento_bloqueios: 'editar',
  atendimento_exclusao: 'editar',
};

function eu(permissoes: Eu['permissoes']): Eu {
  return { tipo: 'usuario', id: 9, login: 'bia@clinica.example.com', nome: 'Bia', trocar_senha: false, perfil: 'ATENDIMENTO', permissoes };
}

function mensagem(id: number, papel: MensagemAtendimento['papel'], parcial: Partial<MensagemAtendimento> = {}): MensagemAtendimento {
  return {
    id,
    papel,
    tipo: 'texto',
    texto: `mensagem ${id}`,
    autor_nome: null,
    criado_em: `2026-10-15T13:${String(id % 60).padStart(2, '0')}:00`,
    ...parcial,
  } as MensagemAtendimento;
}

function detalhe(parcial: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 7,
    numero_id: 3,
    numero_apelido: 'Recepção',
    jid: '5585984662609@s.whatsapp.net',
    nome: null,
    estado: 'ia',
    ultimo_cliente_em: '2026-10-15T13:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-15T13:00:00',
    aguardando_humano_desde: null,
    bloqueado: false,
    ultima_mensagem: 'oi',
    motivo_transferencia: null,
    mensagens: [mensagem(1, 'user'), mensagem(2, 'user'), mensagem(3, 'assistant'), mensagem(4, 'assistant'), mensagem(5, 'atendente', { autor_nome: 'Ana' })],
    eventos: [],
    pedidos: [],
    ...parcial,
  } as DetalheAtendimento;
}

function evento(id: number, para: 'ia' | 'silenciada' | 'humano', minuto: number) {
  return {
    id,
    tipo: 'estado_alterado',
    de: null,
    para,
    origem: 'painel',
    dados: {},
    criado_em: `2026-10-15T13:${String(minuto).padStart(2, '0')}:00`,
  };
}

let http: HttpTestingController;
let fixture: ComponentFixture<ConversaPage>;

async function abrir(d: DetalheAtendimento, permissoes: Eu['permissoes'] = FUNCOES): Promise<HTMLElement> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: 'cliente/conversas', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(eu(permissoes));
  TestBed.inject(PainelDoClienteService).painel.set({ ...PAINEL_DE_OPERACAO, modo: 'cliente', responsavel: true });
  fixture = TestBed.createComponent(ConversaPage);
  fixture.componentRef.setInput('id', '7');
  await estabilizar(fixture);
  http.expectOne('/api/atendimento/conversas/7').flush(d);
  await estabilizar(fixture);
  http.match('/api/cliente/painel').forEach((r) => r.flush({ ...PAINEL_DE_OPERACAO, modo: 'cliente', responsavel: true, ia_por_numero: [] }));
  await estabilizar(fixture);
  return fixture.nativeElement as HTMLElement;
}

async function abrirOpcoes(el: HTMLElement): Promise<void> {
  (el.querySelector('[data-opcoes]') as HTMLButtonElement).click();
  await estabilizar(fixture);
  http.match('/api/atendimento/conversas/7/memoria').forEach((r) =>
    r.flush({ chave_ativa: false, lembrar: false, nome_preferido: null, sobre: '', resumo: '', atualizado_em: null, fatos: [] }),
  );
  await estabilizar(fixture);
}

afterEach(() => {
  localStorage.clear();
  vi.restoreAllMocks();
});

describe('CAU5.16.1 e CAU5.16.2: a conversa aberta é um chat', () => {
  it('o cabeçalho traz o número formatado, o selo, "Eu respondo" e "Opções da conversa"; o aviso da IA fica no campo de resposta', async () => {
    const el = await abrir(detalhe({ estado: 'humano' }));
    expect(texto(el.querySelector('[data-contato]'))).toBe('(85) 98466-2609');
    expect(el.innerHTML).not.toContain('@s.whatsapp.net');
    expect(texto(el.querySelector('[data-situacao]'))).toBe('Com a equipe');
    expect(el.querySelector('[data-acao="assumir"]')).toBeNull();
    expect(texto(el.querySelector('[data-opcoes]'))).toBe('Opções da conversa');
    fixture.destroy();
    TestBed.resetTestingModule();
    const ia = await abrir(detalhe({ estado: 'ia', nome: 'Paciente Exemplo' }));
    expect(texto(ia.querySelector('[data-contato]'))).toBe('Paciente Exemplo');
    expect(texto(ia.querySelector('[data-acao="assumir"]'))).toBe('Eu respondo');
    expect(texto(ia.querySelector('[data-aviso-ia]'))).toBe('Ao responder, a IA para de responder esta conversa.');
    fixture.destroy();
  });

  it('as mensagens têm rolagem própria e o campo de resposta vem depois dela, fora da rolagem', async () => {
    const el = await abrir(detalhe());
    const rolagem = el.querySelector('[data-rolagem]')!;
    const envio = el.querySelector('[data-envio]')!;
    expect(rolagem.querySelector('[data-mensagens]')).not.toBeNull();
    expect(rolagem.contains(envio)).toBe(false);
    expect(rolagem.compareDocumentPosition(envio) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(el.querySelector('.conversa-chat__topo')!.compareDocumentPosition(rolagem) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    fixture.destroy();
  });

  it('a conversa abre na última mensagem e uma mensagem nova só rola quem estava no fim', async () => {
    let altura = 1000;
    vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockImplementation(function (this: HTMLElement) {
      return this.hasAttribute('data-rolagem') ? altura : 0;
    });
    vi.spyOn(HTMLElement.prototype, 'clientHeight', 'get').mockImplementation(function (this: HTMLElement) {
      return this.hasAttribute('data-rolagem') ? 400 : 0;
    });
    const el = await abrir(detalhe());
    const rolagem = el.querySelector('[data-rolagem]') as HTMLElement;
    expect(rolagem.scrollTop).toBe(1000);

    // quem está lendo o começo não é puxado para o fim
    rolagem.scrollTop = 0;
    altura = 1300;
    (fixture.componentInstance as unknown as { carregar(silencioso: boolean): void }).carregar(true);
    http.expectOne('/api/atendimento/conversas/7').flush(detalhe({ mensagens: [...detalhe().mensagens, mensagem(6, 'user')] }));
    await estabilizar(fixture);
    expect(rolagem.scrollTop).toBe(0);

    // quem está no fim acompanha
    rolagem.scrollTop = 900;
    (fixture.componentInstance as unknown as { carregar(silencioso: boolean): void }).carregar(true);
    http.expectOne('/api/atendimento/conversas/7').flush(detalhe({ mensagens: [...detalhe().mensagens, mensagem(6, 'user'), mensagem(7, 'user')] }));
    altura = 1500; // a lista cresceu com a mensagem nova, depois de medido que a pessoa estava no fim
    await estabilizar(fixture);
    expect(rolagem.scrollTop).toBe(1500);
    fixture.destroy();
  });

  it('"Configurar esta conversa" vem recolhido e abre e fecha por "Opções da conversa"', async () => {
    const el = await abrir(detalhe());
    const botao = el.querySelector('[data-opcoes]') as HTMLButtonElement;
    expect(botao.getAttribute('aria-expanded')).toBe('false');
    expect(el.querySelector('[data-config]')).toBeNull();
    await abrirOpcoes(el);
    expect(botao.getAttribute('aria-expanded')).toBe('true');
    expect(el.querySelector('[data-config]')).not.toBeNull();
    botao.click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-config]')).toBeNull();
    fixture.destroy();
  });

  it('as mensagens anteriores entram em cima e o botão some quando o servidor diz que acabou', async () => {
    const el = await abrir(detalhe({ mensagens_anteriores: true }));
    const botao = el.querySelector('[data-anteriores]') as HTMLButtonElement;
    expect(botao).not.toBeNull();
    botao.click();
    const pedido = http.expectOne((r) => r.url === '/api/atendimento/conversas/7/mensagens');
    expect(pedido.request.params.get('antes_de')).toBe('1');
    pedido.flush({ mensagens: [mensagem(-1, 'user', { texto: 'bem antiga' })], proximo: null });
    await estabilizar(fixture);
    expect(texto(el)).toContain('bem antiga');
    expect(el.querySelector('[data-anteriores]')).toBeNull();
    fixture.destroy();
  });
});

describe('CAU5.16.4: a janela das últimas mensagens anda com o polling', () => {
  it('com as anteriores carregadas, o que sai da janela por cima entra em anteriores (sem buraco)', async () => {
    const el = await abrir(detalhe({ mensagens_anteriores: true, mensagens: [mensagem(10, 'user'), mensagem(11, 'assistant')] }));
    (el.querySelector('[data-anteriores]') as HTMLButtonElement).click();
    http.expectOne((r) => r.url === '/api/atendimento/conversas/7/mensagens').flush({ mensagens: [mensagem(5, 'user', { texto: 'anterior cinco' })], proximo: 5 });
    await estabilizar(fixture);
    // a janela anda: a 10 sai por cima
    (fixture.componentInstance as unknown as { carregar(silencioso: boolean): void }).carregar(true);
    http.expectOne('/api/atendimento/conversas/7').flush(detalhe({ mensagens_anteriores: true, mensagens: [mensagem(11, 'assistant'), mensagem(12, 'user')] }));
    await estabilizar(fixture);
    const textos = texto(el.querySelector('[data-mensagens]'));
    expect(textos).toContain('anterior cinco');
    expect(textos).toContain('mensagem 10');
    expect(textos).toContain('mensagem 12');
    expect(el.querySelectorAll('[data-mensagens] app-bolha-mensagem').length).toBe(4);
    fixture.destroy();
  });
});

describe('CAU5.16.5: o rótulo do autor só aparece quando muda quem fala', () => {
  it('cliente, IA e equipe: a etiqueta só no começo de cada sequência; a IA sempre aparece como "IA"', async () => {
    const el = await abrir(detalhe());
    const bolhas = Array.from(el.querySelectorAll('app-bolha-mensagem'));
    const etiquetas = bolhas.map((b) => texto(b.querySelector('[data-autor]')));
    // 1 e 2: cliente (a segunda sem etiqueta); 3 e 4: IA (as duas com "IA"); 5: equipe
    expect(etiquetas).toEqual(['Cliente', '', 'IA', 'IA', 'Equipe']);
    // a hora continua em todas
    expect(bolhas.every((b) => b.querySelector('time') !== null)).toBe(true);
    fixture.destroy();
  });

  it('duas pessoas da equipe seguidas são duas sequências; a mesma pessoa, uma', async () => {
    const el = await abrir(
      detalhe({
        mensagens: [
          mensagem(1, 'atendente', { autor_nome: 'Ana' }),
          mensagem(2, 'atendente', { autor_nome: 'Ana' }),
          mensagem(3, 'atendente', { autor_nome: 'Bruno' }),
        ],
      }),
    );
    const etiquetas = Array.from(el.querySelectorAll('app-bolha-mensagem')).map((b) => texto(b.querySelector('[data-autor]')));
    expect(etiquetas).toEqual(['Equipe', '', 'Equipe']);
    fixture.destroy();
  });
});

describe('CAU5.16.5: a bolha só agrupa quando pedem (equipe, Modo sombra e Memória não mudam)', () => {
  @Component({
    imports: [BolhaMensagem],
    template: `<app-bolha-mensagem [item]="item" [agruparAutor]="agrupar" />`,
  })
  class Hospedeiro {
    agrupar = false;
    item = { lado: 'contato' as const, tipo: 'texto' as const, texto: 'oi', criadoEm: '2026-10-15T13:00:00', inicioDeSequencia: false };
  }

  it('sem agruparAutor a etiqueta aparece mesmo no meio da sequência; com ele, some', async () => {
    const f = TestBed.createComponent(Hospedeiro);
    f.detectChanges();
    expect(f.nativeElement.querySelector('[data-autor]')).not.toBeNull();
    f.componentInstance.agrupar = true;
    f.destroy();
    const g = TestBed.createComponent(Hospedeiro);
    g.componentInstance.agrupar = true;
    g.detectChanges();
    expect(g.nativeElement.querySelector('[data-autor]')).toBeNull();
    g.destroy();
  });
});

describe('CAU5.16.6: apagar os dados do contato', () => {
  it('fica separado por uma linha e a confirmação mostra o nome do contato', async () => {
    const el = await abrir(detalhe({ nome: 'Paciente Exemplo' }));
    (el.querySelector('[data-mais-opcoes]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const menu = el.querySelector('[data-mais-opcoes-menu]')!;
    const separador = menu.querySelector('[data-separador]')!;
    const apagar = menu.querySelector('[data-acao="apagar"]')!;
    expect(separador.compareDocumentPosition(apagar) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(menu.querySelector('[data-acao="bloquear"]')!.compareDocumentPosition(separador) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    (apagar as HTMLButtonElement).click();
    await estabilizar(fixture);
    const confirmacao = texto(el.querySelector('[data-confirmar-apagar]'));
    expect(texto(el.querySelector('[data-nome-a-apagar]'))).toBe('Paciente Exemplo');
    expect(confirmacao).toContain('Paciente Exemplo');
    expect(confirmacao).toContain('4 últimos números');
    fixture.destroy();
  });

  it('sem nome, a confirmação mostra o número como a pessoa lê; os 4 dígitos continuam sendo pedidos', async () => {
    const el = await abrir(detalhe());
    (el.querySelector('[data-mais-opcoes]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-acao="apagar"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-nome-a-apagar]'))).toBe('(85) 98466-2609');
    const campo = el.querySelector('[data-confirmar-apagar] input') as HTMLInputElement;
    const enviar = el.querySelector('[data-confirmar-apagar] button') as HTMLButtonElement;
    expect(enviar.disabled).toBe(true);
    campo.value = '2609';
    campo.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    expect(enviar.disabled).toBe(false);
    fixture.destroy();
  });
});

describe('CAU5.16.7: "O que aconteceu" abre com os dois últimos eventos', () => {
  const tres = { eventos: [evento(1, 'humano', 1), evento(2, 'ia', 2), evento(3, 'silenciada', 3)] };

  it('mostra os dois últimos e o "Ver tudo (3)" mostra todos', async () => {
    const el = await abrir(detalhe(tres));
    await abrirOpcoes(el);
    (el.querySelector('[data-historico]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    let linhas = Array.from(el.querySelectorAll('[data-historico-lista] li')).map((l) => texto(l));
    expect(linhas.length).toBe(2);
    expect(linhas[0]).toContain('A conversa voltou para a IA');
    expect(linhas[1]).toContain('A IA foi pausada nesta conversa');
    const verTudo = el.querySelector('[data-ver-tudo]') as HTMLButtonElement;
    expect(texto(verTudo)).toBe('Ver tudo (3)');
    verTudo.click();
    await estabilizar(fixture);
    linhas = Array.from(el.querySelectorAll('[data-historico-lista] li')).map((l) => texto(l));
    expect(linhas.length).toBe(3);
    expect(el.querySelector('[data-ver-tudo]')).toBeNull();
    fixture.destroy();
  });

  it('com dois eventos ou menos não há "Ver tudo"', async () => {
    const el = await abrir(detalhe({ eventos: [evento(1, 'humano', 1), evento(2, 'ia', 2)] }));
    await abrirOpcoes(el);
    (el.querySelector('[data-historico]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelectorAll('[data-historico-lista] li').length).toBe(2);
    expect(el.querySelector('[data-ver-tudo]')).toBeNull();
    fixture.destroy();
  });
});

// ---- U17: a lista ----

function conversa(id: number, parcial: Partial<ConversaAtendimento> = {}): ConversaAtendimento {
  return {
    conversa_id: id,
    numero_id: id % 2 ? 1 : 2,
    numero_apelido: id % 2 ? 'Recepção' : 'Dra. Ana',
    jid: `558598466${String(1000 + id)}@s.whatsapp.net`,
    nome: `Paciente ${id}`,
    estado: 'ia',
    ultimo_cliente_em: null,
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-11-30T10:00:00',
    aguardando_humano_desde: null,
    bloqueado: false,
    ia_desligada: false,
    ultima_mensagem: `trecho ${id}`,
    ...parcial,
  };
}

function numero(id: number, apelido: string): Numero {
  return {
    id,
    instancia: `atend-${id}`,
    apelido,
    telefone: '5585984662609',
    status: 'conectado',
    status_em: '2026-11-30T10:00:00',
    principal: id === 1,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    conexao: 'conectado',
  };
}

async function abrirLista(lista: ConversaAtendimento[], numeros: Numero[] = [numero(1, 'Recepção'), numero(2, 'Dra. Ana')]): Promise<{ el: HTMLElement; f: ComponentFixture<ConversasPage> }> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(eu(FUNCOES));
  TestBed.inject(PainelDoClienteService).painel.set({
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    responsavel: true,
    menu: ['inicio', 'conversas', 'whatsapp'],
  });
  const f = TestBed.createComponent(ConversasPage);
  f.detectChanges();
  await estabilizar(f, 2);
  for (const r of http.match((r) => r.url === '/api/atendimento/conversas')) r.flush(lista);
  for (const r of http.match('/api/numeros')) r.flush(numeros);
  for (const r of http.match('/api/cliente/painel')) r.flush({ ...PAINEL_DE_OPERACAO, modo: 'cliente', responsavel: true, menu: ['inicio', 'conversas', 'whatsapp'], ia_por_numero: [] });
  await estabilizar(f);
  return { el: f.nativeElement as HTMLElement, f };
}

describe('CAU5.17.1: busca por nome ou número', () => {
  it('o campo existe, a busca vai ao servidor e "nada encontrado" tem texto próprio', async () => {
    const { el, f } = await abrirLista([conversa(1), conversa(2)]);
    const campo = el.querySelector('#conversas-busca') as HTMLInputElement;
    expect(campo).not.toBeNull();
    expect(campo.getAttribute('placeholder')).toBe('Buscar por nome ou número');
    campo.value = '(85) 98466';
    (el.querySelector('[data-busca]') as HTMLFormElement).dispatchEvent(new Event('submit'));
    await estabilizar(f);
    const pedido = http.expectOne((r) => r.url === '/api/atendimento/conversas' && r.params.get('busca') === '(85) 98466');
    pedido.flush([]);
    await estabilizar(f);
    expect(el.querySelector('[data-sem-resultado]')).not.toBeNull();
    expect(el.querySelector('[data-conversa]')).toBeNull();
    f.destroy();
  });
});

describe('CAU5.17.1: a busca fica ao voltar da conversa', () => {
  it('abrir a lista com uma busca já feita relê com ela e mostra no campo', async () => {
    localStorage.setItem('assistente.token', 'tok');
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(EuService).eu.set(eu(FUNCOES));
    TestBed.inject(PainelDoClienteService).painel.set({ ...PAINEL_DE_OPERACAO, modo: 'cliente', responsavel: true, menu: ['inicio', 'conversas'] });
    const servico = TestBed.inject(AtendimentoService);
    servico.filtro.set({ numeroId: 2, estado: 'ia', busca: 'ana' });
    const f = TestBed.createComponent(ConversasPage);
    f.detectChanges();
    await estabilizar(f, 2);
    expect(http.match((r) => r.url === '/api/atendimento/conversas' && r.params.get('busca') === 'ana' && !r.params.get('numero_id')).length).toBeGreaterThan(0);
    http.match(() => true).forEach((r) => r.flush([]));
    await estabilizar(f);
    expect((f.nativeElement.querySelector('#conversas-busca') as HTMLInputElement).value).toBe('ana');
    f.destroy();
  });
});

describe('CAU5.17.2 a CAU5.17.7: uma linha por conversa', () => {
  it('a marca de não lida é ponto, negrito e texto para leitor de tela; a lida não tem nada disso', async () => {
    const { el, f } = await abrirLista([conversa(1, { nao_lida: true }), conversa(2, { nao_lida: false }), conversa(3)]);
    const linhas = Array.from(el.querySelectorAll('[data-conversa]'));
    expect(linhas.length).toBe(3);
    expect(linhas[0].querySelector('[data-nao-lida]')).not.toBeNull();
    expect(linhas[0].classList.contains('conversas-linha--nao-lida')).toBe(true);
    expect(texto(linhas[0].querySelector('.otz-sr-only'))).toBe('Não lida:');
    expect(linhas[1].querySelector('[data-nao-lida]')).toBeNull();
    expect(linhas[2].querySelector('[data-nao-lida]')).toBeNull();
    expect(linhas[1].classList.contains('conversas-linha--nao-lida')).toBe(false);
    f.destroy();
  });

  it('cada linha traz nome, trecho, selo e hora; sem o apelido, o número como a pessoa lê', async () => {
    const { el, f } = await abrirLista([conversa(1, { nome: null, ultima_mensagem: 'Quero marcar' })]);
    const linha = el.querySelector('[data-conversa]')!;
    expect(texto(linha.querySelector('.conversas-linha__nome'))).toBe('(85) 98466-1001');
    expect(texto(linha.querySelector('.conversas-linha__previa'))).toBe('Quero marcar');
    expect(texto(linha.querySelector('[data-situacao]'))).toBe('IA respondendo');
    expect(linha.querySelector('time')).not.toBeNull();
    expect(linha.className).toContain('conversas-linha');
    expect(el.querySelector('.cliente-linha__topo')).toBeNull();
    f.destroy();
  });

  it('com "Todos" os números, cada linha mostra o apelido do número; com um número escolhido, não', async () => {
    const { el, f } = await abrirLista([conversa(1), conversa(2)]);
    const apelidos = Array.from(el.querySelectorAll('[data-conversa] [data-numero]')).map((n) => texto(n));
    expect(apelidos).toEqual(['Recepção', 'Dra. Ana']);
    const seletor = el.querySelector('[data-seletor-numero]') as HTMLSelectElement;
    seletor.value = '1';
    seletor.dispatchEvent(new Event('change'));
    await estabilizar(f);
    for (const r of http.match((r) => r.url === '/api/atendimento/conversas')) r.flush([conversa(1)]);
    await estabilizar(f);
    expect(el.querySelector('[data-conversa] [data-numero]')).toBeNull();
    f.destroy();
  });

  it('com um número só, o apelido do número não aparece', async () => {
    const { el, f } = await abrirLista([conversa(1)], [numero(1, 'Recepção')]);
    expect(el.querySelector('[data-numero]')).toBeNull();
    f.destroy();
  });
});
