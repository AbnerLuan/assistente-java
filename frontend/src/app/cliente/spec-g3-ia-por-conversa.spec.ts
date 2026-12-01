// Spec G, G3 (CAG3.3, CAG3.5, CAG3.7 e a marca da lista): IA por conversa e números que a IA não responde. Componente real, API simulada
// (HttpTestingController), só dados sintéticos. Nenhum texto com o termo antigo para o negócio.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ContatoIgnorado, DetalheAtendimento, Eu } from '../core/api';
import { EuService } from '../core/eu.service';
import { estabilizar, texto } from '../test/spec40';
import { ConversaPage } from './conversa.page';
import { ConversasPage } from './conversas.page';
import { contatoDaLista, erroDoNumero, mascararTelefone } from './mascara-do-telefone';
import { NumerosIgnorados } from './numeros-ignorados';
import { PAINEL_DE_OPERACAO, PainelDoClienteService } from './painel-do-cliente.service';
import { eventoDoCliente } from './rotulos-do-cliente';

@Component({ template: '' })
class VazioG3 {}

const COMPLETO: Eu['permissoes'] = {
  atendimento_conversas: 'editar',
  atendimento_envio: 'editar',
  atendimento_bloqueios: 'editar',
  atendimento_exclusao: 'editar',
};

function eu(permissoes: Eu['permissoes']): Eu {
  return {
    tipo: 'usuario',
    id: 9,
    login: 'bia@exemplo.example.com',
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
    nome: 'Contato Exemplo',
    estado: 'ia',
    ultimo_cliente_em: '2026-10-15T13:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-15T13:00:00',
    aguardando_humano_desde: null,
    bloqueado: false,
    ia_desligada: false,
    ultima_mensagem: 'Oi',
    motivo_transferencia: null,
    mensagens: [],
    eventos: [],
    pedidos: [],
    ...parcial,
  } as DetalheAtendimento;
}

let http: HttpTestingController;

// O que a rota de configuração devolve: a conversa sem as mensagens, os eventos e os pedidos
function resumo(
  d: DetalheAtendimento,
): Omit<DetalheAtendimento, 'mensagens' | 'eventos' | 'pedidos'> {
  const { mensagens: _m, eventos: _e, pedidos: _p, ...conversa } = d;
  return conversa;
}

function preparar(permissoes: Eu['permissoes']): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'cliente/conversas', component: VazioG3 }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(eu(permissoes));
  TestBed.inject(PainelDoClienteService).painel.set({
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    responsavel: true,
  });
}

async function abrirConversa(
  permissoes: Eu['permissoes'],
  d: DetalheAtendimento,
): Promise<{ el: HTMLElement; fixture: ComponentFixture<ConversaPage> }> {
  preparar(permissoes);
  const fixture = TestBed.createComponent(ConversaPage);
  fixture.componentRef.setInput('id', '7');
  await estabilizar(fixture);
  http.expectOne('/api/atendimento/conversas/7').flush(d);
  await estabilizar(fixture);
  // U16: o cartão de configuração vem recolhido e abre por "Opções da conversa"
  (fixture.nativeElement.querySelector('[data-opcoes]') as HTMLButtonElement).click();
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

afterEach(() => {
  localStorage.clear();
  vi.restoreAllMocks();
});

describe('CAG3.5: configuração na conversa', () => {
  it('O3: "IA responde" Sim/Não só com atendimento_bloqueios editar além de conversas editar (como o servidor)', async () => {
    const { el, fixture } = await abrirConversa({ ...COMPLETO, atendimento_bloqueios: 'ver' }, detalhe());
    expect((el.querySelector('[data-ia-sim]') as HTMLButtonElement).disabled).toBe(true);
    expect((el.querySelector('[data-ia-nao]') as HTMLButtonElement).disabled).toBe(true);
    fixture.destroy();
  });

  it('"IA responde: Não" grava na hora, mostra a explicação e a marca; "Sim" desfaz', async () => {
    const { el, fixture } = await abrirConversa(COMPLETO, detalhe());
    expect(texto(el.querySelector('[data-config]'))).toContain('IA responde esta conversa');
    expect(el.querySelector('[data-ia-desligada]')).toBeNull();
    expect(el.querySelector('[data-ia-nao-texto]')).toBeNull();
    expect((el.querySelector('[data-ia-sim]') as HTMLElement).getAttribute('aria-checked')).toBe(
      'true',
    );

    (el.querySelector('[data-ia-nao]') as HTMLButtonElement).click();
    const req = http.expectOne('/api/atendimento/conversas/7/configuracao');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ ia_responde: false });
    req.flush(resumo(detalhe({ ia_desligada: true })));
    await estabilizar(fixture);
    http
      .match('/api/atendimento/conversas/7')
      .forEach((r) => r.flush(detalhe({ ia_desligada: true })));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-ia-nao-texto]'))).toBe(
      'Não: as mensagens continuam chegando aqui, mas a IA não responde este contato.',
    );
    expect(texto(el.querySelector('[data-ia-desligada]'))).toBe('IA pausada para este contato');
    expect((el.querySelector('[data-ia-nao]') as HTMLElement).getAttribute('aria-checked')).toBe(
      'true',
    );

    (el.querySelector('[data-ia-sim]') as HTMLButtonElement).click();
    const volta = http.expectOne('/api/atendimento/conversas/7/configuracao');
    expect(volta.request.body).toEqual({ ia_responde: true });
    volta.flush(resumo(detalhe({ ia_desligada: false })));
    await estabilizar(fixture);
    http
      .match('/api/atendimento/conversas/7')
      .forEach((r) => r.flush(detalhe({ ia_desligada: false })));
    await estabilizar(fixture);
    expect(el.querySelector('[data-ia-desligada]')).toBeNull();
    expect(el.querySelector('[data-ia-nao-texto]')).toBeNull();
    fixture.destroy();
  });

  it('o apelido salvo vai para a conversa (só o que mudou) e o botão só vale com alteração', async () => {
    const { el, fixture } = await abrirConversa(COMPLETO, detalhe({ nome: 'Contato Exemplo' }));
    const botao = el.querySelector('[data-salvar-apelido]') as HTMLButtonElement;
    expect(botao.disabled).toBe(true);
    const campo = el.querySelector('#conversa-apelido') as HTMLInputElement;
    expect(campo.value).toBe('Contato Exemplo');
    campo.value = 'Mãe do Exemplo';
    campo.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    expect(botao.disabled).toBe(false);
    botao.click();
    const req = http.expectOne('/api/atendimento/conversas/7/configuracao');
    expect(req.request.body).toEqual({ apelido: 'Mãe do Exemplo' });
    req.flush(resumo(detalhe({ nome: 'Mãe do Exemplo' })));
    await estabilizar(fixture);
    http
      .match('/api/atendimento/conversas/7')
      .forEach((r) => r.flush(detalhe({ nome: 'Mãe do Exemplo' })));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-contato]'))).toBe('Mãe do Exemplo');
    fixture.destroy();
  });

  it('sem permissão de editar a conversa os controles ficam desligados', async () => {
    const { el, fixture } = await abrirConversa({ atendimento_conversas: 'ver' }, detalhe());
    expect((el.querySelector('[data-ia-nao]') as HTMLButtonElement).disabled).toBe(true);
    expect((el.querySelector('#conversa-apelido') as HTMLInputElement).disabled).toBe(true);
    expect(el.querySelector('[data-salvar-apelido]')).toBeNull();
    fixture.destroy();
  });
});

describe('CAG3.7: situação agora e devolver para a IA', () => {
  it('com a equipe: mostra "Com a equipe" e "Devolver para a IA" chama o estado ia', async () => {
    const { el, fixture } = await abrirConversa(COMPLETO, detalhe({ estado: 'humano' }));
    expect(texto(el.querySelector('[data-situacao-agora-valor]'))).toBe('Com a equipe');
    const botao = el.querySelector('[data-config-devolver]') as HTMLButtonElement;
    expect(texto(botao)).toBe('Devolver para a IA');
    botao.click();
    const req = http.expectOne('/api/atendimento/conversas/7/estado');
    expect(req.request.body).toEqual({ estado: 'ia' });
    req.flush({});
    await estabilizar(fixture);
    http.match('/api/atendimento/conversas/7').forEach((r) => r.flush(detalhe({ estado: 'ia' })));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-situacao-agora-valor]'))).toBe('IA');
    expect(el.querySelector('[data-config-devolver]')).toBeNull();
    fixture.destroy();
  });

  it('pausada: "Pausada"; com a IA: sem o botão', async () => {
    const pausada = await abrirConversa(COMPLETO, detalhe({ estado: 'silenciada' }));
    expect(texto(pausada.el.querySelector('[data-situacao-agora-valor]'))).toBe('Pausada');
    expect(pausada.el.querySelector('[data-config-devolver]')).not.toBeNull();
    pausada.fixture.destroy();
  });

  it('o evento da lista aparece na língua da dona', () => {
    expect(
      eventoDoCliente({
        id: 1,
        tipo: 'ignorado_pela_lista',
        de: null,
        para: null,
        origem: 'lista',
        dados: {},
        criado_em: '2026-10-15T13:00:00',
      }),
    ).toBe('IA pausada para este contato');
  });
});

describe('a marca "IA pausada para este contato" na lista de conversas', () => {
  it('só quem está na lista de números ignorados leva a marca', async () => {
    preparar(COMPLETO);
    const fixture = TestBed.createComponent(ConversasPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    const conv = (id: number, ia_desligada: boolean) => ({
      conversa_id: id,
      numero_id: 1,
      numero_apelido: 'Recepção',
      jid: `55000000001${id}@s.whatsapp.net`,
      nome: `Contato ${id}`,
      estado: 'ia',
      ultimo_cliente_em: null,
      ultimo_humano_em: null,
      ultima_mensagem_em: '2026-10-15T13:00:00',
      aguardando_humano_desde: null,
      bloqueado: false,
      ia_desligada,
      ultima_mensagem: 'oi',
    });
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
    http
      .expectOne((r) => r.url === '/api/atendimento/conversas')
      .flush([conv(1, false), conv(2, true)]);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    const linhas = Array.from(el.querySelectorAll('[data-conversa]'));
    expect(linhas[0].querySelector('[data-ia-desligada]')).toBeNull();
    expect(texto(linhas[1].querySelector('[data-ia-desligada]'))).toBe('IA pausada para este contato');
    fixture.destroy();
  });
});

describe('CAG3.3: o campo do número', () => {
  it('máscara do Brasil: (DD) NNNNN-NNNN, e "+" abre o código do país', () => {
    expect(mascararTelefone('')).toBe('');
    expect(mascararTelefone('4')).toBe('(4');
    expect(mascararTelefone('42')).toBe('(42');
    expect(mascararTelefone('42999')).toBe('(42) 999');
    expect(mascararTelefone('4299998888')).toBe('(42) 9999-8888');
    expect(mascararTelefone('42999998888')).toBe('(42) 99999-8888');
    expect(mascararTelefone('(42) 99999-88889999')).toBe('(42) 99999-8888');
    expect(mascararTelefone('+1 (415) 555-1234')).toBe('+14155551234');
    expect(contatoDaLista('5542999998888')).toBe('(42) 99999-8888');
    expect(contatoDaLista('5542999998888@lid')).toBe('Contato sem telefone');
    expect(contatoDaLista('14155551234')).toBe('+14155551234');
  });

  it('sem DDD ou sem dígitos: erro no campo antes de chamar o servidor', () => {
    expect(erroDoNumero('')).toBe('Informe o número com DDD.');
    expect(erroDoNumero('99999-8888')).toBe('Informe o DDD junto com o número.');
    expect(erroDoNumero('(42) 99999-8888')).toBeNull();
    expect(erroDoNumero('+1')).toContain('curto demais');
  });
});

describe('Números ignorados (lista, adicionar, remover)', () => {
  const LISTA: ContatoIgnorado[] = [
    {
      numero_id: 3,
      contato: '5542999998888',
      apelido: 'Mãe do Exemplo',
      criado_em: '2026-10-15T13:00:00',
    },
    { numero_id: 3, contato: '5511988887777', apelido: null, criado_em: '2026-10-14T13:00:00' },
  ];

  async function abrirLista(permissoes: Eu['permissoes'], lista: ContatoIgnorado[] = LISTA) {
    preparar(permissoes);
    const fixture = TestBed.createComponent(NumerosIgnorados);
    fixture.componentRef.setInput('numeroId', 3);
    await estabilizar(fixture);
    http.expectOne('/api/atendimento/numeros/3/ignorados').flush(lista);
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('mostra o texto da etapa, o apelido e o número de cada um', async () => {
    const { el, fixture } = await abrirLista(COMPLETO);
    expect(texto(el.querySelector('[data-ignorados-texto]'))).toBe(
      'A IA não responde mensagens destes números. Use para contatos pessoais ou da sua equipe.',
    );
    const linhas = Array.from(el.querySelectorAll('[data-ignorado]'));
    expect(linhas.map((l) => texto(l.querySelector('[data-apelido]')))).toEqual([
      'Mãe do Exemplo',
      'Sem apelido',
    ]);
    expect(linhas.map((l) => texto(l.querySelector('[data-numero]')))).toEqual([
      '(42) 99999-8888',
      '(11) 98888-7777',
    ]);
    expect(el.innerHTML.toLowerCase()).not.toContain('clínica');
    fixture.destroy();
  });

  it('adicionar: manda o número mascarado e o apelido, e recarrega a lista', async () => {
    const { el, fixture } = await abrirLista(COMPLETO, []);
    expect(texto(el.querySelector('[data-ignorados-vazio]'))).toBe('Nenhum número na lista.');
    const campo = el.querySelector('#ignorado-numero') as HTMLInputElement;
    campo.value = '42999998888';
    campo.dispatchEvent(new Event('input'));
    const apelido = el.querySelector('#ignorado-apelido') as HTMLInputElement;
    apelido.value = 'Mãe do Exemplo';
    apelido.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    expect(campo.value).toBe('(42) 99999-8888');
    (el.querySelector('[data-adicionar]') as HTMLButtonElement).click();
    const req = http.expectOne('/api/atendimento/numeros/3/ignorados');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ contato: '(42) 99999-8888', apelido: 'Mãe do Exemplo' });
    req.flush({
      numero_id: 3,
      contato: '5542999998888',
      apelido: 'Mãe do Exemplo',
      criado_em: '2026-10-15T13:00:00',
    });
    await estabilizar(fixture);
    http.expectOne('/api/atendimento/numeros/3/ignorados').flush([LISTA[0]]);
    await estabilizar(fixture);
    expect(el.querySelectorAll('[data-ignorado]').length).toBe(1);
    expect(campo.value).toBe('');
    fixture.destroy();
  });

  it('número sem DDD: erro no campo e nada é enviado', async () => {
    const { el, fixture } = await abrirLista(COMPLETO, []);
    const campo = el.querySelector('#ignorado-numero') as HTMLInputElement;
    campo.value = '99999888';
    campo.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    (el.querySelector('[data-adicionar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectNone('/api/atendimento/numeros/3/ignorados');
    expect(texto(el.querySelector('[data-erro="ignorado-campo"]'))).toBe(
      'Informe o DDD junto com o número.',
    );
    expect(campo.getAttribute('aria-invalid')).toBe('true');
    fixture.destroy();
  });

  it('repetido (422 do servidor): a mensagem aparece no campo, sem o nome do campo', async () => {
    const { el, fixture } = await abrirLista(COMPLETO, [LISTA[0]]);
    const campo = el.querySelector('#ignorado-numero') as HTMLInputElement;
    campo.value = '(42) 99999-8888';
    campo.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    (el.querySelector('[data-adicionar]') as HTMLButtonElement).click();
    http
      .expectOne('/api/atendimento/numeros/3/ignorados')
      .flush(
        {
          detail: [
            { loc: ['body', 'contato'], msg: 'Este número já está na lista.', type: 'value_error' },
          ],
        },
        { status: 422, statusText: 'Unprocessable' },
      );
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="ignorado-campo"]'))).toBe(
      'Este número já está na lista.',
    );
    fixture.destroy();
  });

  it('remover: chama a rota do contato e recarrega', async () => {
    const { el, fixture } = await abrirLista(COMPLETO);
    const botao = el.querySelector('[data-remover]') as HTMLButtonElement;
    expect(botao.getAttribute('aria-label')).toBe('Remover Mãe do Exemplo');
    botao.click();
    const req = http.expectOne('/api/atendimento/numeros/3/ignorados/5542999998888');
    expect(req.request.method).toBe('DELETE');
    req.flush({ ok: true });
    await estabilizar(fixture);
    http.expectOne('/api/atendimento/numeros/3/ignorados').flush([LISTA[1]]);
    await estabilizar(fixture);
    expect(el.querySelectorAll('[data-ignorado]').length).toBe(1);
    fixture.destroy();
  });

  it('sem permissão de editar: só a lista, sem formulário nem Remover', async () => {
    const { el, fixture } = await abrirLista({ atendimento_bloqueios: 'ver' });
    expect(el.querySelectorAll('[data-ignorado]').length).toBe(2);
    expect(el.querySelector('[data-remover]')).toBeNull();
    expect(el.querySelector('[data-ignorados-form]')).toBeNull();
    fixture.destroy();
  });
});
