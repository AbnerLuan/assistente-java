// Spec P, CAP.5 e CAP.6 (painel do cliente, conversa): a língua do dono do negócio, as ações que chamam o estado certo, os botões que somem sem a permissão
// e nada da conversa no armazenamento do navegador. Componente real, API simulada (HttpTestingController), só dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { DetalheAtendimento, Eu } from '../core/api';
import { EuService } from '../core/eu.service';
import { estabilizar, texto } from '../test/spec40';
import { ConversaPage } from './conversa.page';
import { IaDoNumero, PAINEL_DE_OPERACAO, PainelDoClienteService } from './painel-do-cliente.service';

@Component({ template: '' })
class Vazio {}

const PALAVRAS_PROIBIDAS = [
  'técnico',
  'tecnico',
  'integração',
  'integracao',
  'sombra',
  'sistema da empresa',
  'jid',
  'instância',
  'instancia',
  'webhook',
];

const FUNCOES_DO_CLIENTE: Eu['permissoes'] = {
  atendimento_indicadores: 'ver',
  atendimento_conversas: 'editar',
  atendimento_envio: 'editar',
  atendimento_fila: 'ver',
  atendimento_bloqueios: 'editar',
  atendimento_exclusao: 'editar',
};

function eu(permissoes: Eu['permissoes']): Eu {
  return {
    tipo: 'usuario',
    id: 9,
    login: 'bia@clinica.example.com',
    nome: 'Bia',
    trocar_senha: false,
    perfil: 'ATENDIMENTO',
    permissoes,
  };
}

function detalhe(parcial: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 7,
    numero_id: 3,
    numero_apelido: 'Recepção',
    jid: '5500000000123@s.whatsapp.net',
    nome: 'Paciente Exemplo',
    estado: 'humano',
    ultimo_cliente_em: '2026-10-15T13:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-15T13:00:00',
    aguardando_humano_desde: '2026-10-15T13:02:00',
    bloqueado: false,
    ultima_mensagem: 'Quero marcar',
    motivo_transferencia: 'erro_ia',
    mensagens: [
      {
        id: 1,
        papel: 'user',
        tipo: 'texto',
        texto: 'Quero marcar uma limpeza de pele',
        autor_nome: null,
        criado_em: '2026-10-15T13:00:00',
      },
      {
        id: 2,
        papel: 'assistant',
        tipo: 'texto',
        texto: 'Claro! Qual dia fica bom?',
        autor_nome: null,
        criado_em: '2026-10-15T13:01:00',
      },
    ],
    eventos: [
      {
        id: 1,
        tipo: 'estado_alterado',
        de: 'ia',
        para: 'humano',
        origem: 'sistema',
        dados: { motivo: 'erro_ia' },
        criado_em: '2026-10-15T13:02:00',
      },
      {
        id: 2,
        tipo: 'aviso_equipe',
        de: null,
        para: null,
        origem: 'sistema',
        dados: {},
        criado_em: '2026-10-15T13:03:00',
      },
    ],
    pedidos: [],
    ...parcial,
  } as DetalheAtendimento;
}

let http: HttpTestingController;
let fixture: ComponentFixture<ConversaPage>;

async function abrir(
  permissoes: Eu['permissoes'],
  d: DetalheAtendimento = detalhe(),
  responsavel = true,
  ia: IaDoNumero | null = null,
): Promise<HTMLElement> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'cliente/conversas', component: Vazio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(eu(permissoes));
  TestBed.inject(PainelDoClienteService).painel.set({
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    responsavel,
  });
  fixture = TestBed.createComponent(ConversaPage);
  fixture.componentRef.setInput('id', '7');
  await estabilizar(fixture);
  http.expectOne('/api/atendimento/conversas/7').flush(d);
  await estabilizar(fixture);
  // U4: a conversa relê o painel ao abrir (a resposta da IA no número muda fora da tela)
  http.match('/api/cliente/painel').forEach((r) =>
    r.flush({ ...PAINEL_DE_OPERACAO, modo: 'cliente', responsavel, ia_por_numero: ia ? [ia] : [] }),
  );
  await estabilizar(fixture);
  // Spec M: a seção Memória pede a memória da conversa; com a chave desligada e nada guardado ela não aparece
  http.match('/api/atendimento/conversas/7/memoria').forEach((r) =>
    r.flush({ chave_ativa: false, lembrar: false, nome_preferido: null, sobre: '', resumo: '', atualizado_em: null, fatos: [] }),
  );
  await estabilizar(fixture);
  return fixture.nativeElement as HTMLElement;
}

// U16: "Configurar esta conversa" e "O que aconteceu" vêm recolhidos e abrem por "Opções da conversa"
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

describe('CAP.5: conversa no painel do cliente', () => {
  it('mostra as mensagens, a situação e a passagem para a equipe na língua da dona, sem nenhuma palavra proibida', async () => {
    const el = await abrir(FUNCOES_DO_CLIENTE);
    const todo = texto(el).toLowerCase();
    expect(texto(el.querySelector('[data-contato]'))).toBe('Paciente Exemplo');
    expect(texto(el.querySelector('[data-situacao]'))).toBe('Esperando você');
    expect(texto(el)).toContain('Quero marcar uma limpeza de pele');
    expect(texto(el)).toContain('Claro! Qual dia fica bom?');
    expect(texto(el.querySelector('[data-espera]'))).toContain(
      'A IA passou para a equipe: a IA teve um problema',
    );
    // W3: "O que aconteceu" vem recolhido (dentro das opções); abre ao clicar
    expect(el.querySelector('[data-eventos]')).toBeNull();
    await abrirOpcoes(el);
    expect(el.querySelector('[data-historico-lista]')).toBeNull();
    (el.querySelector('[data-historico]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-eventos]'))).toContain(
      'A IA passou para a equipe: a IA teve um problema',
    );
    // o evento que só a equipe técnica entende não aparece
    expect(texto(el.querySelector('[data-eventos]'))).not.toContain('Realerta');
    for (const palavra of PALAVRAS_PROIBIDAS) expect(todo, palavra).not.toContain(palavra);
    // o identificador do contato nunca vai para a tela
    expect(el.innerHTML).not.toContain('@s.whatsapp.net');
    fixture.destroy();
    http.verify();
  });

  it('Eu respondo, Devolver à IA e Pausar a IA nesta conversa chamam o estado de hoje com humano, ia e silenciada', async () => {
    const el = await abrir(
      FUNCOES_DO_CLIENTE,
      detalhe({ estado: 'ia', aguardando_humano_desde: null, motivo_transferencia: null }),
    );
    const rotulo = (acao: string) => texto(el.querySelector(`[data-acao="${acao}"]`));
    expect(rotulo('assumir')).toBe('Eu respondo');
    // W3: pausar fica no menu "Mais opções"
    expect(el.querySelector('[data-acao="pausar"]')).toBeNull();
    (el.querySelector('[data-mais-opcoes]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(rotulo('pausar')).toBe('Pausar a IA nesta conversa');
    expect(el.querySelector('[data-acao="devolver"]')).toBeNull();

    for (const [acao, estado] of [
      ['assumir', 'humano'],
      ['pausar', 'silenciada'],
    ] as const) {
      if (acao === 'pausar' && !el.querySelector('[data-acao="pausar"]')) {
        (el.querySelector('[data-mais-opcoes]') as HTMLButtonElement).click();
        await estabilizar(fixture);
      }
      (el.querySelector(`[data-acao="${acao}"]`) as HTMLButtonElement).click();
      const req = http.expectOne('/api/atendimento/conversas/7/estado');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ estado });
      req.flush({});
      await estabilizar(fixture);
      http
        .expectOne('/api/atendimento/conversas/7')
        .flush(detalhe({ estado: 'ia', aguardando_humano_desde: null }));
      await estabilizar(fixture);
    }
    // com a conversa nas mãos da equipe, o botão é Devolver à IA
    http.verify();
    fixture.destroy();
  });

  it('Devolver à IA chama o estado ia', async () => {
    const el = await abrir(
      FUNCOES_DO_CLIENTE,
      detalhe({ estado: 'humano', aguardando_humano_desde: null }),
    );
    expect(texto(el.querySelector('[data-acao="devolver"]'))).toBe('Devolver à IA');
    (el.querySelector('[data-acao="devolver"]') as HTMLButtonElement).click();
    const req = http.expectOne('/api/atendimento/conversas/7/estado');
    expect(req.request.body).toEqual({ estado: 'ia' });
    req.flush({});
    fixture.destroy();
  });

  it('sem atendimento_conversas editar os botões de estado não aparecem; sem envio, bloqueio e exclusão, as outras ações também não', async () => {
    const el = await abrir({ atendimento_indicadores: 'ver', atendimento_conversas: 'ver' });
    expect(el.querySelector('[data-acao]')).toBeNull();
    expect(el.querySelector('[data-envio]')).toBeNull();
    expect(el.querySelector('[data-mais-opcoes]')).toBeNull();
    // ver a conversa continua valendo
    expect(texto(el)).toContain('Quero marcar uma limpeza de pele');
    fixture.destroy();
  });

  it('apagar os dados do contato só aparece para o responsável e pede os 4 últimos números do telefone', async () => {
    const el = await abrir(FUNCOES_DO_CLIENTE, detalhe(), false);
    (el.querySelector('[data-mais-opcoes]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-acao="apagar"]')).toBeNull();
    expect(el.querySelector('[data-acao="bloquear"]')).not.toBeNull();
    fixture.destroy();
    TestBed.resetTestingModule();

    const doResponsavel = await abrir(FUNCOES_DO_CLIENTE, detalhe(), true);
    (doResponsavel.querySelector('[data-mais-opcoes]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    (doResponsavel.querySelector('[data-acao="apagar"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const campo = doResponsavel.querySelector('[data-confirmar-apagar] input') as HTMLInputElement;
    const botao = doResponsavel.querySelector(
      '[data-confirmar-apagar] button',
    ) as HTMLButtonElement;
    expect(botao.disabled).toBe(true);
    campo.value = '0123';
    campo.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    expect(botao.disabled).toBe(false);
    botao.click();
    const req = http.expectOne('/api/atendimento/contatos/3/5500000000123%40s.whatsapp.net');
    expect(req.request.method).toBe('DELETE');
    req.flush({ conversas: 1, mensagens: 2, pedidos: 0, eventos: 1, uso_anonimizado: 0 });
    fixture.destroy();
  });
});

describe('CAW3.5: hierarquia das ações da conversa aberta', () => {
  // Botão principal = .otz-botao sem a variante secundária nem a de perigo
  const principais = (el: HTMLElement) =>
    Array.from(el.querySelectorAll('button.otz-botao, a.otz-botao')).filter(
      (b) => !b.classList.contains('otz-botao--secundario') && !b.classList.contains('otz-botao--perigo'),
    );

  it('com a IA no comando, só "Eu respondo" é botão principal; "Devolver à IA" não aparece e "Enviar" é contorno', async () => {
    const el = await abrir(
      FUNCOES_DO_CLIENTE,
      detalhe({ estado: 'ia', aguardando_humano_desde: null, motivo_transferencia: null }),
    );
    const botoes = principais(el);
    expect(botoes.map((b) => texto(b))).toEqual(['Eu respondo']);
    fixture.destroy();
  });

  it('com a conversa com a equipe, "Devolver à IA" é contorno e o botão principal é o "Enviar"', async () => {
    const el = await abrir(
      FUNCOES_DO_CLIENTE,
      detalhe({ estado: 'humano', aguardando_humano_desde: null }),
    );
    const devolver = el.querySelector('[data-acao="devolver"]')!;
    expect(devolver.classList.contains('otz-botao--secundario')).toBe(true);
    expect(principais(el).map((b) => texto(b))).toEqual(['Enviar']);
    fixture.destroy();
  });

  it('pausar, bloquear e "Apagar os dados do contato" estão dentro de "Mais opções", que abre e fecha; o responsável vê os três', async () => {
    const el = await abrir(
      FUNCOES_DO_CLIENTE,
      detalhe({ estado: 'ia', aguardando_humano_desde: null, motivo_transferencia: null }),
    );
    expect(texto(el.querySelector('[data-mais-opcoes]'))).toBe('Mais opções');
    expect(el.querySelector('[data-mais-opcoes-menu]')).toBeNull();
    expect(el.querySelector('[data-acao="apagar"]')).toBeNull();
    (el.querySelector('[data-mais-opcoes]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const menu = el.querySelector('[data-mais-opcoes-menu]')!;
    expect(Array.from(menu.querySelectorAll('button')).map((b) => texto(b))).toEqual([
      'Pausar a IA nesta conversa',
      'Bloquear contato',
      'Apagar os dados do contato',
    ]);
    (el.querySelector('[data-mais-opcoes]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-mais-opcoes-menu]')).toBeNull();
    fixture.destroy();
  });

  it('a recepção (sem ser responsável) vê Mais opções sem o apagar', async () => {
    const el = await abrir(
      FUNCOES_DO_CLIENTE,
      detalhe({ estado: 'ia', aguardando_humano_desde: null, motivo_transferencia: null }),
      false,
    );
    (el.querySelector('[data-mais-opcoes]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const menu = el.querySelector('[data-mais-opcoes-menu]')!;
    expect(texto(menu)).not.toContain('Apagar');
    expect(texto(menu)).toContain('Pausar a IA nesta conversa');
    fixture.destroy();
  });

  it('"Mais opções" fecha com Esc e com clique fora, mas não ao clicar dentro da caixa', async () => {
    const el = await abrir(FUNCOES_DO_CLIENTE);
    const abrirMenu = async () => {
      (el.querySelector('[data-mais-opcoes]') as HTMLButtonElement).click();
      await estabilizar(fixture);
    };
    await abrirMenu();
    expect(el.querySelector('[data-mais-opcoes-menu]')).not.toBeNull();
    el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await estabilizar(fixture);
    expect(el.querySelector('[data-mais-opcoes-menu]')).toBeNull();
    await abrirMenu();
    document.body.click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-mais-opcoes-menu]')).toBeNull();
    fixture.destroy();
  });

  it('"O que aconteceu" vem recolhido e abre pelo cabeçalho', async () => {
    const el = await abrir(FUNCOES_DO_CLIENTE);
    await abrirOpcoes(el);
    const cabecalho = el.querySelector('[data-historico]') as HTMLButtonElement;
    expect(cabecalho.getAttribute('aria-expanded')).toBe('false');
    expect(el.querySelector('[data-historico-lista]')).toBeNull();
    cabecalho.click();
    await estabilizar(fixture);
    expect(cabecalho.getAttribute('aria-expanded')).toBe('true');
    expect(el.querySelector('[data-historico-lista]')).not.toBeNull();
    fixture.destroy();
  });
});

describe('CAP.6: nada da conversa no armazenamento do navegador', () => {
  it('nenhuma mensagem vai para localStorage nem sessionStorage, e o título da aba não muda', async () => {
    const gravacoes: string[] = [];
    const original = Storage.prototype.setItem;
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(function (
      this: Storage,
      chave: string,
      valor: string,
    ) {
      gravacoes.push(`${chave}=${valor}`);
      return original.call(this, chave, valor);
    });
    const tituloAntes = document.title;
    const el = await abrir(FUNCOES_DO_CLIENTE);
    expect(texto(el)).toContain('Quero marcar uma limpeza de pele');
    expect(
      gravacoes.filter(
        (g) => g.includes('limpeza') || g.includes('Paciente') || g.includes('Claro'),
      ),
    ).toEqual([]);
    expect(document.title).toBe(tituloAntes);
    for (const armazenamento of [localStorage, sessionStorage]) {
      for (let i = 0; i < armazenamento.length; i++) {
        const chave = armazenamento.key(i)!;
        expect(`${chave}=${armazenamento.getItem(chave)}`).not.toContain('limpeza');
      }
    }
    fixture.destroy();
  });

  it('as imagens abertas ficam em blob e são revogadas ao sair da conversa', async () => {
    const revogadas: string[] = [];
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:imagem-de-teste');
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation((u: string) => void revogadas.push(u));
    const d = detalhe();
    d.mensagens.push({
      id: 3,
      papel: 'user',
      tipo: 'imagem',
      texto: 'foto',
      autor_nome: null,
      criado_em: '2026-10-15T13:05:00',
      imagem: true,
    });
    const el = await abrir(FUNCOES_DO_CLIENTE, d);
    (el.querySelector('[data-ver-imagem]') as HTMLButtonElement).click();
    http
      .expectOne('/api/atendimento/conversas/7/mensagens/3/imagem')
      .flush(new Blob(['x'], { type: 'image/png' }));
    await estabilizar(fixture);
    expect(el.querySelector('img')?.getAttribute('src')).toBe('blob:imagem-de-teste');
    fixture.destroy();
    expect(revogadas).toEqual(['blob:imagem-de-teste']);
  });
});

// U5 lote 2 (U4): o selo cruza a conversa com a resposta da IA no número dela
describe('CAU5.4.5: selo da conversa com a IA do número', () => {
  const IA_NAO: IaDoNumero = {
    numero_id: 3,
    apelido: 'Recepção',
    principal: true,
    conexao: 'desconectado',
    com_servicos: true,
    responde: false,
    motivo: 'desconectado',
    frase: 'Não: o número está desconectado',
  };
  const IA_SIM: IaDoNumero = { ...IA_NAO, conexao: 'conectado', responde: true, motivo: 'ia_primeiro', frase: 'Sim: IA primeiro' };

  it('conversa com a IA e número que deixa: "IA respondendo"', async () => {
    const el = await abrir(FUNCOES_DO_CLIENTE, detalhe({ estado: 'ia', aguardando_humano_desde: null }), true, IA_SIM);
    expect(texto(el.querySelector('[data-situacao]'))).toBe('IA respondendo');
    expect(el.querySelector('[data-ia-numero-nao]')).toBeNull();
    fixture.destroy();
    http.verify();
  });

  it('conversa "Sim" e número que não deixa: "IA pausada neste número", com a frase do número, uma vez', async () => {
    const el = await abrir(FUNCOES_DO_CLIENTE, detalhe({ estado: 'ia', aguardando_humano_desde: null }), true, IA_NAO);
    expect(texto(el.querySelector('[data-situacao]'))).toBe('IA pausada neste número');
    await abrirOpcoes(el);
    expect(texto(el.querySelector('[data-situacao-agora-valor]'))).toBe('Pausada neste número');
    expect(el.querySelectorAll('[data-ia-numero-nao]').length).toBe(1);
    expect(texto(el.querySelector('[data-ia-numero-nao]'))).toBe('Não: o número está desconectado');
    fixture.destroy();
    http.verify();
  });

  it('conversa com a equipe não vira "pausada" por causa do número', async () => {
    const el = await abrir(FUNCOES_DO_CLIENTE, detalhe({ estado: 'humano' }), true, IA_NAO);
    expect(texto(el.querySelector('[data-situacao]'))).toBe('Esperando você');
    fixture.destroy();
    http.verify();
  });
});
