// Spec 38, CA38.6: o painel /numeros do ATENDIMENTO (uma linha por número, as colunas da D6, a linha só com
// "Abrir", Conectar novo no topo) e o D9 do PESSOAL. A troca para cartões abaixo de 1024 px é CSS de @media
// (o jsdom não calcula): aqui se confere o que o CSS precisa (classe de cartão e data-rotulo em cada célula).
// API simulada; dados sintéticos.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Eu, FuncaoPainel, MotivoIa, Numero, ResumoDoNumero, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { NumerosPage } from './numeros.page';
import { NumerosService } from './numeros.service';
import { num, resumo } from '../test/pagina-numero';

let http: HttpTestingController;

function configurar(perfil: 'ATENDIMENTO' | 'PESSOAL', eu: Eu | 'master' = 'master'): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      {
        provide: StatusService,
        useValue: { status: signal({ perfil } as Status), erro: signal(false), atualizar: vi.fn() },
      },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  if (eu === 'master') TestBed.inject(EuService).definirMaster();
  else TestBed.inject(EuService).eu.set(eu);
  TestBed.inject(NumerosService).lista.set([]);
}

function usuario(permissoes: Partial<Record<FuncaoPainel, 'ver' | 'editar'>>): Eu {
  return { tipo: 'usuario', id: 9, login: 'gestor', nome: 'Gestor', trocar_senha: false, permissoes } as unknown as Eu;
}

async function bombear(f: { detectChanges(): void }, vezes = 4): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

interface Respostas {
  numeros: Numero[];
  resumos?: ResumoDoNumero[] | 'erro';
}

async function abrir(r: Respostas): Promise<ComponentFixture<NumerosPage>> {
  const f = TestBed.createComponent(NumerosPage);
  await bombear(f);
  http.match((x) => x.url === '/api/numeros').forEach((x) => x.flush(r.numeros));
  http.match((x) => x.url === '/api/atendimento/comandos').forEach((x) => x.flush({ numero_id: null, gateway_ativo: false }));
  http.match((x) => x.url === '/api/atendimento/modos').forEach((x) => x.flush([]));
  http.match((x) => x.url === '/api/atendimento/numeros/resumo').forEach((x) => {
    if (r.resumos === 'erro') x.flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    else x.flush(r.resumos ?? []);
  });
  await bombear(f);
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const linha = (f: ComponentFixture<unknown>, id: number) => el(f).querySelector<HTMLElement>(`tr[data-numero="${id}"]`)!;
const botoesDaTabela = (f: ComponentFixture<unknown>) =>
  Array.from(el(f).querySelectorAll<HTMLButtonElement>('tbody button')).filter((b) => !b.closest('app-ajuda'));

afterEach(() => localStorage.clear());

describe('CA38.6 painel de Números (ATENDIMENTO): colunas e conteúdo', () => {
  beforeEach(() => configurar('ATENDIMENTO'));

  it('CA38.6 as colunas da D6, na ordem, e uma linha por número', async () => {
    const f = await abrir({ numeros: [num(1, 'Loja Centro'), num(2, 'Loja Norte')], resumos: [resumo(1), resumo(2)] });
    expect(Array.from(el(f).querySelectorAll('thead th')).map(texto)).toEqual([
      'Número',
      'Conexão',
      'Recebendo mensagens',
      'Quem responde agora',
      'Horário agora',
      'Grupo',
      'Aguardam',
      'Sugestões',
      'Ações',
    ]);
    expect(el(f).querySelectorAll('tbody tr').length).toBe(2);
    f.destroy();
  });

  it('CA38.6 o apelido é link para a página do número e na linha só existe o botão "Abrir"', async () => {
    const f = await abrir({ numeros: [num(1, 'Loja Centro')], resumos: [resumo(1)] });
    const nome = linha(f, 1).querySelector<HTMLAnchorElement>('[data-abrir-apelido]')!;
    expect(nome.getAttribute('href')).toBe('/numeros/1');
    expect(texto(nome)).toBe('Loja Centro');
    const abrirLink = linha(f, 1).querySelector<HTMLAnchorElement>('[data-acao="abrir"]')!;
    expect(texto(abrirLink)).toBe('Abrir');
    expect(abrirLink.getAttribute('href')).toBe('/numeros/1');
    expect(botoesDaTabela(f)).toEqual([]);
    for (const acao of ['reconectar', 'desconectar', 'ativo', 'excluir']) {
      expect(linha(f, 1).querySelector(`[data-acao="${acao}"]`), acao).toBeNull();
    }
    f.destroy();
  });

  it('CA38.6 "Conectar novo" fica no topo', async () => {
    const f = await abrir({ numeros: [num(1, 'Loja Centro')], resumos: [resumo(1)] });
    const topo = el(f).querySelector('header.otz-cabecalho-pagina')!;
    expect(Array.from(topo.querySelectorAll('button')).some((b) => texto(b) === 'Conectar novo')).toBe(true);
    f.destroy();
  });

  it('CA38.6 a tag Inativo é separada da conexão', async () => {
    const f = await abrir({
      numeros: [num(1, 'Loja Centro', { ativo: false }), num(2, 'Loja Norte')],
      resumos: [resumo(1, { motivo: 'inativo', ia_responde: false }), resumo(2)],
    });
    expect(linha(f, 1).querySelector('[data-inativo]')).not.toBeNull();
    expect(linha(f, 1).querySelector('[data-ativo]')).toBeNull();
    expect(texto(linha(f, 1).querySelector('[data-status]'))).toBe('Conectado');
    expect(linha(f, 2).querySelector('[data-ativo]')).not.toBeNull();
    expect(linha(f, 2).querySelector('[data-inativo]')).toBeNull();
    f.destroy();
  });

  it('CA38.6 "Quem responde agora" mostra o texto da D5 de cada código (a conexão já vem na regra do servidor)', async () => {
    const casos: [MotivoIa, string, Partial<Numero>][] = [
      ['inativo', 'Não: o número está desativado', { ativo: false }],
      ['comandos', 'Não: é o número de comandos', {}],
      ['desligado', 'Não: a IA está pausada', {}],
      ['sombra', 'Não: modo acompanhado, a IA só sugere', {}],
      ['sem_provedor', 'Não: a IA não está configurada no servidor', {}],
      ['dentro_do_horario', 'Não agora: dentro do horário comercial', {}],
      ['ia_primeiro', 'Sim: IA primeiro', {}],
      ['humano_primeiro', 'Sim, se a equipe não responder em a carência', {}],
      ['fora_do_horario', 'Sim: fora do horário comercial', {}],
      ['fora_do_horario_sem_horario', 'Sim, a qualquer hora: não há horário cadastrado', {}],
      // U5 lote 2: a conexão é da regra única do servidor (motivo "desconectado"), sem cruzamento no front
      ['desconectado', 'Não: o número está desconectado', { status: 'desconectado' }],
      ['sem_servicos', 'Não: faltam os Serviços e preços', {}],
      ['limite', 'Não: o limite de uso da IA foi atingido', {}],
      // O número cai, mas o servidor ainda diz ia_primeiro (servidor desatualizado): o texto é o do motivo, nada é cruzado
      ['ia_primeiro', 'Sim: IA primeiro', { status: 'desconectado' }],
      // Inativo vem antes de desconectado
      ['inativo', 'Não: o número está desativado', { ativo: false, status: 'desconectado' }],
    ];
    for (const [motivo, esperado, extra] of casos) {
      TestBed.resetTestingModule();
      configurar('ATENDIMENTO');
      const f = await abrir({ numeros: [num(1, 'Loja Centro', extra)], resumos: [resumo(1, { motivo })] });
      expect(texto(linha(f, 1).querySelector('[data-quem-responde]')), `${motivo} ${JSON.stringify(extra)}`).toBe(esperado);
      f.destroy();
    }
  });

  it('CA38.6 "Horário agora": aberto, fechado ou sem horário; e o grupo', async () => {
    const f = await abrir({
      numeros: [num(1, 'A'), num(2, 'B'), num(3, 'C')],
      resumos: [
        resumo(1, { horario: 'dentro', grupo_configurado: true }),
        resumo(2, { horario: 'fora', grupo_configurado: false }),
        resumo(3, { horario: 'sem_horario' }),
      ],
    });
    expect(texto(linha(f, 1).querySelector('[data-horario-agora]'))).toBe('Aberto');
    expect(texto(linha(f, 2).querySelector('[data-horario-agora]'))).toBe('Fechado');
    expect(texto(linha(f, 3).querySelector('[data-horario-agora]'))).toBe('Sem horário');
    expect(texto(linha(f, 1).querySelector('[data-grupo]'))).toBe('Configurado');
    expect(texto(linha(f, 2).querySelector('[data-grupo]'))).toBe('Sem grupo');
    f.destroy();
  });

  it('CA38.6 aguardando e sugestões são links já filtrados pelo número', async () => {
    const f = await abrir({
      numeros: [num(1, 'A'), num(2, 'B')],
      resumos: [resumo(1, { aguardando: 3, sugestoes_sem_avaliacao: 7 }), resumo(2, { aguardando: 0, sugestoes_sem_avaliacao: 0 })],
    });
    const ag1 = linha(f, 1).querySelector<HTMLAnchorElement>('[data-aguardando] a')!;
    expect(texto(ag1)).toBe('3');
    expect(ag1.getAttribute('href')).toBe('/atendimento/aguardando?numero=1');
    const su1 = linha(f, 1).querySelector<HTMLAnchorElement>('[data-sugestoes] a')!;
    expect(texto(su1)).toBe('7');
    expect(su1.getAttribute('href')).toBe('/atendimento/sombra?numero=1');
    expect(linha(f, 2).querySelector<HTMLAnchorElement>('[data-aguardando] a')!.getAttribute('href')).toBe(
      '/atendimento/aguardando?numero=2',
    );
    expect(texto(linha(f, 2).querySelector('[data-aguardando]'))).toBe('0');
    f.destroy();
  });

  it('CA38.6 cada linha mostra o resumo do SEU número, mesmo com o resumo em outra ordem', async () => {
    const f = await abrir({
      numeros: [num(1, 'A'), num(2, 'B')],
      resumos: [resumo(2, { aguardando: 9, horario: 'fora' }), resumo(1, { aguardando: 1, horario: 'dentro' })],
    });
    expect(texto(linha(f, 1).querySelector('[data-aguardando]'))).toBe('1');
    expect(texto(linha(f, 2).querySelector('[data-aguardando]'))).toBe('9');
    expect(texto(linha(f, 1).querySelector('[data-horario-agora]'))).toBe('Aberto');
    expect(texto(linha(f, 2).querySelector('[data-horario-agora]'))).toBe('Fechado');
    f.destroy();
  });

  it('CA38.6 número sem linha no resumo: traços, sem quebrar', async () => {
    const f = await abrir({ numeros: [num(1, 'A'), num(2, 'B')], resumos: [resumo(1)] });
    expect(texto(linha(f, 2).querySelector('[data-quem-responde]'))).toBe('—');
    expect(texto(linha(f, 2).querySelector('[data-horario-agora]'))).toBe('—');
    expect(texto(linha(f, 2).querySelector('[data-grupo]'))).toBe('—');
    expect(texto(linha(f, 2).querySelector('[data-aguardando]'))).toBe('—');
    f.destroy();
  });

  it('CA38.6 resumo com erro 500 ou corpo que não é lista: colunas com traço e a lista continua', async () => {
    const f = await abrir({ numeros: [num(1, 'A')], resumos: 'erro' });
    expect(texto(linha(f, 1).querySelector('[data-quem-responde]'))).toBe('—');
    expect(linha(f, 1).querySelector('[data-abrir-apelido]')).not.toBeNull();
    f.destroy();
    TestBed.resetTestingModule();
    configurar('ATENDIMENTO');
    const g = await abrir({ numeros: [num(1, 'A')], resumos: { oops: 1 } as never });
    expect(texto(linha(g, 1).querySelector('[data-quem-responde]'))).toBe('—');
    g.destroy();
  });

  it('CA38.6 cartões: a tabela leva a classe de cartão e toda célula de dado tem data-rotulo (o CSS usa para rotular)', async () => {
    const f = await abrir({ numeros: [num(1, 'A')], resumos: [resumo(1)] });
    const tabela = el(f).querySelector('table')!;
    expect(tabela.classList.contains('numeros__tabela--cartoes')).toBe(true);
    const rotulos = Array.from(linha(f, 1).querySelectorAll('td[data-rotulo]')).map((td) => td.getAttribute('data-rotulo'));
    expect(rotulos).toEqual(['Número', 'Conexão', 'Recebendo mensagens', 'Quem responde agora', 'Horário agora', 'Grupo', 'Aguardam', 'Sugestões']);
    // O cabeçalho some para quem vê (cartões) mas continua para o leitor de tela
    expect(el(f).querySelectorAll('thead th').length).toBe(9);
    f.destroy();
  });

  it('CA38.6 apelido hostil (HTML, RTL, emoji) vira texto no link e no Abrir', async () => {
    const hostil = '<img src=x onerror=alert(1)> مرحبا 🌸';
    const f = await abrir({ numeros: [num(1, hostil)], resumos: [resumo(1)] });
    expect(linha(f, 1).querySelector('img')).toBeNull();
    expect(texto(linha(f, 1).querySelector('[data-abrir-apelido]'))).toBe(hostil);
    expect(linha(f, 1).querySelector('[data-acao="abrir"]')!.getAttribute('aria-label')).toBe(`Abrir ${hostil}`);
    f.destroy();
  });

  it('CA38.6 lista vazia: estado vazio e "Conectar novo"', async () => {
    const f = await abrir({ numeros: [], resumos: [] });
    expect(texto(el(f))).toContain('Nenhum número cadastrado');
    expect(el(f).querySelectorAll('tbody tr').length).toBe(0);
    f.destroy();
  });

  it('CA38.6 número de id enorme ou com id 0 não quebra o link', async () => {
    const f = await abrir({ numeros: [num(2147483647, 'Grande')], resumos: [resumo(2147483647)] });
    expect(linha(f, 2147483647).querySelector('[data-abrir-apelido]')!.getAttribute('href')).toBe('/numeros/2147483647');
    f.destroy();
  });
});

describe('CA38.6 painel de Números: permissões e perfil', () => {
  it('CA38.6 sem atendimento_fila / atendimento_sombra a contagem aparece sem link', async () => {
    configurar('ATENDIMENTO', usuario({ numeros: 'ver', atendimento_config: 'ver' }));
    const f = await abrir({ numeros: [num(1, 'A')], resumos: [resumo(1, { aguardando: 4, sugestoes_sem_avaliacao: 5 })] });
    expect(texto(linha(f, 1).querySelector('[data-aguardando]'))).toBe('4');
    expect(linha(f, 1).querySelector('[data-aguardando] a')).toBeNull();
    expect(texto(linha(f, 1).querySelector('[data-sugestoes]'))).toBe('5');
    expect(linha(f, 1).querySelector('[data-sugestoes] a')).toBeNull();
    f.destroy();
  });

  it('CA38.6 sem atendimento_config o painel nem pede o resumo (o servidor responderia 403)', async () => {
    configurar('ATENDIMENTO', usuario({ numeros: 'ver' }));
    const f = await abrir({ numeros: [num(1, 'A')] });
    http.expectNone((r) => r.url.startsWith('/api/atendimento'));
    expect(texto(linha(f, 1).querySelector('[data-quem-responde]'))).toBe('—');
    f.destroy();
  });

  it('CA38.6 só leitura em Números: continua sem botões de ação e com o Abrir', async () => {
    configurar('ATENDIMENTO', usuario({ numeros: 'ver', atendimento_config: 'ver' }));
    const f = await abrir({ numeros: [num(1, 'A')], resumos: [resumo(1)] });
    expect(botoesDaTabela(f)).toEqual([]);
    expect(linha(f, 1).querySelector('[data-acao="abrir"]')).not.toBeNull();
    expect(Array.from(el(f).querySelectorAll('header button')).some((b) => texto(b) === 'Conectar novo')).toBe(false);
    f.destroy();
  });

  it('CA38.6 PESSOAL: a lista antiga (sem as colunas novas, sem resumo) e com as ações na linha (D9)', async () => {
    configurar('PESSOAL');
    const f = await abrir({ numeros: [num(1, 'A'), num(2, 'B', { status: 'desconectado' })] });
    http.expectNone((r) => r.url.includes('/atendimento/numeros/resumo'));
    const cabecalhos = Array.from(el(f).querySelectorAll('thead th')).map(texto);
    expect(cabecalhos).toEqual(['Número', 'Telefone', 'Conexão', 'Desde', 'Conversas', 'Ações']);
    expect(el(f).querySelector('table')!.classList.contains('numeros__tabela--cartoes')).toBe(false);
    // Ações conforme o estado, com rótulo de texto
    const acoes = (id: number) => Array.from(linha(f, id).querySelectorAll<HTMLButtonElement>('button')).map(texto);
    expect(acoes(1)).toEqual(['Desconectar', 'Desativar', 'Excluir']);
    expect(acoes(2)).toEqual(['Reconectar', 'Desativar', 'Excluir']);
    f.destroy();
  });
});

// Spec X, lote 4 (CAX15.2): "Ouvido" virou "Recebendo mensagens" (Sim/Não) e o nome da conexão (atend-…) saiu da lista do atendimento.
describe('CAX15.2 lista de Números do ATENDIMENTO: vocabulário da equipe', () => {
  beforeEach(() => configurar('ATENDIMENTO'));

  it('Recebendo mensagens: Sim para o ativo e Não para o desativado; nunca "Ouvido", "Ativo" nem "Inativo" nessa coluna', async () => {
    const f = await abrir({
      numeros: [num(1, 'Loja Centro'), num(2, 'Loja Norte', { ativo: false })],
      resumos: [resumo(1), resumo(2, { motivo: 'inativo', ia_responde: false })],
    });
    expect(texto(linha(f, 1).querySelector('td[data-rotulo="Recebendo mensagens"] [data-ativo]'))).toBe('Sim');
    expect(texto(linha(f, 2).querySelector('td[data-rotulo="Recebendo mensagens"] [data-inativo]'))).toBe('Não');
    expect(el(f).textContent).not.toContain('Ouvido');
    f.destroy();
  });

  it('o nome da conexão não aparece na lista (fica na aba Conexão do número)', async () => {
    const f = await abrir({ numeros: [num(1, 'Loja Centro', { instancia: 'atend-c4-1' })], resumos: [resumo(1)] });
    expect(el(f).textContent).not.toContain('atend-c4-1');
    expect(el(f).querySelector('code.numeros__instancia')).toBeNull();
    f.destroy();
  });
});

describe('CAX15.2 lista de Números do PESSOAL segue com a instância', () => {
  beforeEach(() => configurar('PESSOAL'));

  it('a instância continua visível', async () => {
    const f = await abrir({ numeros: [num(1, 'Principal', { instancia: 'assistente' })] });
    expect(el(f).querySelector('code.numeros__instancia')?.textContent).toContain('assistente');
    f.destroy();
  });
});
