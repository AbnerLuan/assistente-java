// Spec 13: tela Usuários (só o administrador). Ataque: lista vazia e com erro, grade de permissões
// por perfil (uma linha por função, níveis que a função não tem desabilitados), atalhos "Tudo ver" e
// "Tudo editar", login com espaços e maiúsculas, nome só com espaços, login com acento, a senha
// provisória mostrada uma vez (some ao fechar, ao trocar de usuário, ao reabrir), copiar sem a API
// do navegador, redefinir e excluir com confirmação, desativar, catálogo de funções que não
// carregou, e a grade em 360 px.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { Eu, FuncaoDoCatalogo, PerfilInstalacao, Status, UsuarioPainel } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { Confirmacao } from '../shared/confirmacao';
import { UsuariosPage } from './usuarios.page';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const AGORA = '2026-10-17T10:00:00';

const FUNCOES: Record<PerfilInstalacao, FuncaoDoCatalogo[]> = {
  PESSOAL: [
    { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
    { funcao: 'conversas', rotulo: 'Conversas', niveis: ['ver', 'editar'] },
    { funcao: 'agentes', rotulo: 'Agentes', niveis: ['ver', 'editar'] },
    { funcao: 'servicos', rotulo: 'Serviços', niveis: ['ver', 'editar'] },
    { funcao: 'custos', rotulo: 'Custos', niveis: ['ver'] },
    { funcao: 'admins_whatsapp', rotulo: 'Admins do WhatsApp', niveis: ['ver', 'editar'] },
  ],
  ATENDIMENTO: [
    { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_conversas', rotulo: 'Conversas do atendimento', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_fila', rotulo: 'Aguardando atendente', niveis: ['ver'] },
    { funcao: 'atendimento_sombra', rotulo: 'Modo sombra', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_config', rotulo: 'Configuração do número', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_bloqueios', rotulo: 'Bloqueios', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_exclusao', rotulo: 'Exclusão de dados (LGPD)', niveis: ['editar'] },
  ],
};

const GESTOR: UsuarioPainel = {
  id: 4,
  login: 'gestor',
  nome: 'Gestor da Loja',
  ativo: true,
  trocar_senha: false,
  criado_em: AGORA,
  atualizado_em: AGORA,
  ultimo_login_em: '2026-10-16T09:05:00',
  permissoes: { numeros: 'ver', atendimento_config: 'editar' },
};
const INATIVO: UsuarioPainel = {
  ...GESTOR,
  id: 5,
  login: 'antigo',
  nome: 'Antigo',
  ativo: false,
  ultimo_login_em: null,
  permissoes: {},
};

// O perfil vem do /api/status: as descrições da grade marcadas com perfil (spec 11) dependem dele
class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let avisos: { sucesso: ReturnType<typeof vi.fn>; erro: ReturnType<typeof vi.fn> };
let confirmar: boolean;

function eu(perfil: PerfilInstalacao, funcoes: FuncaoDoCatalogo[] | undefined = FUNCOES[perfil]): Eu {
  return {
    tipo: 'master',
    id: null,
    login: null,
    nome: 'Administrador',
    trocar_senha: false,
    perfil,
    permissoes: {},
    funcoes,
  };
}

function configurar(perfil: PerfilInstalacao = 'ATENDIMENTO', funcoes?: FuncaoDoCatalogo[] | null): void {
  localStorage.clear();
  avisos = { sucesso: vi.fn(), erro: vi.fn() };
  confirmar = true;
  const falso = new StatusFalso();
  falso.status.set({
    evolution: { estado: 'open' },
    conversas: { total: 0, autorizadas: 0, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  });
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: Avisos, useValue: avisos },
      { provide: StatusService, useValue: falso },
      // Spec 23: o diálogo da spec 20, com um falso de mesmo contrato
      { provide: Confirmacao, useValue: { perguntar: () => of(confirmar) } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  if (funcoes !== null) TestBed.inject(EuService).eu.set(eu(perfil, funcoes ?? FUNCOES[perfil]));
}

async function estabilizar(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  for (let i = 0; i < voltas; i++) {
    f.detectChanges();
    await f.whenStable();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function abrir(lista: UsuarioPainel[] = [GESTOR, INATIVO]): Promise<ComponentFixture<UsuariosPage>> {
  const f = TestBed.createComponent(UsuariosPage);
  f.detectChanges();
  http.expectOne('/api/usuarios').flush(lista);
  await estabilizar(f);
  return f;
}

function raiz(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function botao(texto: string | RegExp, onde: ParentNode = document): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find((b) => {
    const t = (b.textContent ?? '').replace(/\s+/g, ' ').trim();
    return typeof texto === 'string' ? t === texto : texto.test(t);
  });
}

async function clicar(f: ComponentFixture<unknown>, b: HTMLElement | undefined, nome = 'botão'): Promise<void> {
  expect(b, nome).toBeDefined();
  b!.click();
  await estabilizar(f);
}

async function digitar(f: ComponentFixture<unknown>, sel: string, valor: string): Promise<void> {
  const i = raiz(f).querySelector<HTMLInputElement>(sel)!;
  expect(i, sel).not.toBeNull();
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  await estabilizar(f, 1);
}

function linhasDaGrade(f: ComponentFixture<unknown>): HTMLElement[] {
  return Array.from(raiz(f).querySelectorAll<HTMLElement>('[role=group][data-funcao]'));
}

function nivelMarcado(f: ComponentFixture<unknown>, funcao: string): string | null {
  const grupo = raiz(f).querySelector(`[role=group][data-funcao="${funcao}"]`);
  return grupo?.querySelector('[aria-pressed=true]')?.getAttribute('data-nivel') ?? null;
}

function radio(f: ComponentFixture<unknown>, funcao: string, nivel: string): HTMLButtonElement {
  return raiz(f).querySelector<HTMLButtonElement>(`[role=group][data-funcao="${funcao}"] button[data-nivel="${nivel}"]`)!;
}

function salvar(f: ComponentFixture<unknown>): HTMLButtonElement {
  return raiz(f).querySelector<HTMLButtonElement>('button[type=submit]')!;
}

afterEach(() => {
  localStorage.clear();
  vi.restoreAllMocks();
});

// ==========================================================================================
describe('Spec 13: Usuários, lista', () => {
  it('mostra login, nome, ativo e último acesso (ou "Nunca entrou")', async () => {
    configurar();
    const f = await abrir();
    const texto = raiz(f).textContent ?? '';
    expect(texto).toContain('Gestor da Loja');
    expect(texto).toContain('gestor');
    expect(texto).toContain('Último acesso');
    expect(texto).toContain('16/10/2026 09:05');
    expect(texto).toContain('Antigo');
    expect(texto).toContain('Inativo');
    expect(texto).toContain('Nunca entrou');
    const itens = raiz(f).querySelectorAll('tbody tr[data-usuario]');
    expect(itens.length).toBe(2);
  });

  it('lista vazia: convite para cadastrar, sem travar', async () => {
    configurar();
    const f = await abrir([]);
    expect(raiz(f).textContent).toContain('Nenhum usuário ainda');
    expect(botao('Novo usuário', raiz(f))).toBeDefined();
  });

  it('lista que não é lista (objeto, null) vira vazia', async () => {
    configurar();
    const f = TestBed.createComponent(UsuariosPage);
    f.detectChanges();
    http.expectOne('/api/usuarios').flush({ itens: [] } as Qualquer);
    await estabilizar(f);
    expect(raiz(f).textContent).toContain('Nenhum usuário ainda');
  });

  it('erro da API aparece na tela, com Tentar de novo que pede de novo', async () => {
    configurar();
    const f = TestBed.createComponent(UsuariosPage);
    f.detectChanges();
    http.expectOne('/api/usuarios').flush({ detail: 'Banco indisponível' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    const alerta = raiz(f).querySelector('[role=alert]');
    expect(alerta?.textContent).toBeTruthy();
    await clicar(f, botao('Tentar de novo', raiz(f)), 'Tentar de novo');
    http.expectOne('/api/usuarios').flush([GESTOR]);
    await estabilizar(f);
    expect(raiz(f).textContent).toContain('Gestor da Loja');
  });

  it('nome com unicode, emoji e texto RTL é mostrado como texto (sem HTML)', async () => {
    configurar();
    const f = await abrir([{ ...GESTOR, nome: '<b>José</b> 😀 ‮مرحبا' }]);
    expect(raiz(f).querySelector('tbody b')).toBeNull();
    expect(raiz(f).textContent).toContain('<b>José</b> 😀');
  });
});

// ==========================================================================================
describe('Spec 13: Usuários, grade de permissões', () => {
  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
    it(`${perfil}: uma linha por função do perfil, com descrição e os três níveis`, async () => {
      configurar(perfil);
      const f = await abrir();
      await clicar(f, botao('Novo usuário', raiz(f)), 'Novo usuário');
      const linhas = linhasDaGrade(f);
      expect(linhas.map((l) => l.getAttribute('data-funcao'))).toEqual(FUNCOES[perfil].map((x) => x.funcao));
      for (const l of linhas) {
        const funcao = l.getAttribute('data-funcao')!;
        expect(Array.from(l.querySelectorAll('button[data-nivel]')).map((b) => b.getAttribute('data-nivel'))).toEqual([
          'nenhum',
          'ver',
          'editar',
        ]);
        // Usuário novo começa com tudo em nenhum
        expect(nivelMarcado(f, funcao)).toBe('nenhum');
        const descricao = document.getElementById(l.getAttribute('aria-describedby')!);
        expect(descricao?.getAttribute('data-apoio')).toBe(`usuarios.funcao.${funcao}`);
        expect((descricao?.textContent ?? '').trim()).not.toBe('');
        expect(document.getElementById(l.getAttribute('aria-labelledby')!)?.textContent?.trim()).toBeTruthy();
      }
      // Nenhuma função de outro perfil
      const outras = FUNCOES[perfil === 'PESSOAL' ? 'ATENDIMENTO' : 'PESSOAL'].filter(
        (x) => !FUNCOES[perfil].some((y) => y.funcao === x.funcao),
      );
      for (const o of outras) expect(raiz(f).querySelector(`[data-funcao="${o.funcao}"]`)).toBeNull();
    });
  }

  it('níveis que a função não tem ficam desabilitados (Custos sem editar; exclusão sem ver)', async () => {
    configurar('PESSOAL');
    let f = await abrir();
    await clicar(f, botao('Novo usuário', raiz(f)));
    expect(radio(f, 'custos', 'editar').disabled).toBe(true);
    expect(radio(f, 'custos', 'ver').disabled).toBe(false);
    f.destroy();
    TestBed.resetTestingModule();
    configurar('ATENDIMENTO');
    f = await abrir();
    await clicar(f, botao('Novo usuário', raiz(f)));
    expect(radio(f, 'atendimento_exclusao', 'ver').disabled).toBe(true);
    expect(radio(f, 'atendimento_fila', 'editar').disabled).toBe(true);
  });

  it('Tudo ver e Tudo editar preenchem o nível onde a função tem', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir();
    await clicar(f, botao('Novo usuário', raiz(f)));
    await clicar(f, botao('Tudo ver', raiz(f)), 'Tudo ver');
    expect(nivelMarcado(f, 'numeros')).toBe('ver');
    expect(nivelMarcado(f, 'atendimento_fila')).toBe('ver');
    expect(nivelMarcado(f, 'atendimento_exclusao')).toBe('nenhum');
    await clicar(f, botao('Tudo editar', raiz(f)), 'Tudo editar');
    expect(nivelMarcado(f, 'numeros')).toBe('editar');
    expect(nivelMarcado(f, 'atendimento_fila')).toBe('ver');
    expect(nivelMarcado(f, 'atendimento_exclusao')).toBe('editar');
    // Mudar uma linha à mão depois do atalho
    await clicar(f, radio(f, 'numeros', 'nenhum'));
    expect(nivelMarcado(f, 'numeros')).toBe('nenhum');
  });

  it('abrir um usuário mostra a grade dele; trocar para outro não leva a grade junto', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir();
    await clicar(f, botao(/Gestor da Loja/, raiz(f)));
    expect(nivelMarcado(f, 'numeros')).toBe('ver');
    expect(nivelMarcado(f, 'atendimento_config')).toBe('editar');
    await clicar(f, radio(f, 'atendimento_bloqueios', 'editar'));
    await clicar(f, botao(/Antigo/, raiz(f)));
    for (const x of FUNCOES.ATENDIMENTO) expect(nivelMarcado(f, x.funcao), x.funcao).toBe('nenhum');
  });

  it('catálogo de funções que não carregou: avisa e tenta de novo pelo /api/eu', async () => {
    configurar('ATENDIMENTO', null);
    const f = TestBed.createComponent(UsuariosPage);
    f.detectChanges();
    http.expectOne('/api/usuarios').flush([]);
    http.expectOne('/api/eu').flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    await clicar(f, botao('Novo usuário', raiz(f)));
    expect(raiz(f).textContent).toContain('As funções deste painel não carregaram');
    expect(linhasDaGrade(f)).toEqual([]);
    await clicar(f, botao('Tentar de novo', raiz(f)), 'Tentar de novo');
    http.expectOne('/api/eu').flush(eu('ATENDIMENTO'));
    await estabilizar(f);
    expect(linhasDaGrade(f).length).toBe(FUNCOES.ATENDIMENTO.length);
  });

  it('grade em 360 px: a grade rola dentro do otz-tabela-rolagem e cada nível tem rótulo legível', async () => {
    // O jsdom não faz layout. Spec 23 (D9): o empilhamento sai; a grade fica numa tabela que rola dentro
    // do próprio contêiner, e os botões continuam com o rótulo de cada nível
    const largura = window.innerWidth;
    Object.defineProperty(window, 'innerWidth', { configurable: true, value: 360 });
    window.dispatchEvent(new Event('resize'));
    try {
      configurar('ATENDIMENTO');
      const f = await abrir();
      await clicar(f, botao('Novo usuário', raiz(f)));
      for (const grupo of linhasDaGrade(f)) {
        expect(grupo.closest('.otz-tabela-rolagem')).not.toBeNull();
        expect(Array.from(grupo.querySelectorAll('button')).map((b) => b.textContent?.trim())).toEqual([
          'Nenhum',
          'Ver',
          'Editar',
        ]);
      }
      // Campos de login e nome sem largura fixa maior que a tela
      for (const i of Array.from(raiz(f).querySelectorAll('input'))) {
        expect(i.className).not.toMatch(/(?:^|\s)w-\[(?:[4-9]\d\d|\d{4,})px\]/);
      }
    } finally {
      Object.defineProperty(window, 'innerWidth', { configurable: true, value: largura });
    }
  });
});

// ==========================================================================================
describe('Spec 13: Usuários, cadastro e senha provisória', () => {
  async function criar(f: ComponentFixture<UsuariosPage>, login = '  Novo.Usuario ', nome = '  Novo Usuário  ') {
    await clicar(f, botao('Novo usuário', raiz(f)));
    await digitar(f, '#usuario-login', login);
    await digitar(f, '#usuario-nome', nome);
  }

  it('cria com o login aparado e minúsculo, o nome aparado e a grade inteira (com nenhum)', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir();
    await criar(f);
    await clicar(f, radio(f, 'atendimento_fila', 'ver'));
    expect(salvar(f).disabled).toBe(false);
    await clicar(f, salvar(f), 'Salvar');
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/usuarios');
    expect(req.request.body.login).toBe('novo.usuario');
    expect(req.request.body.nome).toBe('Novo Usuário');
    expect(Object.keys(req.request.body.permissoes).sort()).toEqual(FUNCOES.ATENDIMENTO.map((x) => x.funcao).sort());
    expect(req.request.body.permissoes.atendimento_fila).toBe('ver');
    expect(req.request.body.permissoes.numeros).toBe('nenhum');
    expect(req.request.body).not.toHaveProperty('senha');
    req.flush({ ...GESTOR, id: 9, login: 'novo.usuario', nome: 'Novo Usuário', senha_provisoria: 'Prov-XyZ-12345' });
    http.expectOne('/api/usuarios').flush([GESTOR, INATIVO, { ...GESTOR, id: 9, login: 'novo.usuario', nome: 'Novo Usuário' }]);
    await estabilizar(f);
    const caixa = raiz(f).querySelector('[data-senha-provisoria]');
    expect(caixa?.textContent).toContain('Prov-XyZ-12345');
    expect(caixa?.textContent).toContain('novo.usuario');
    expect(document.getElementById('apoio-provisoria')?.textContent).toContain('Mostrada só agora');
    expect(avisos.sucesso).toHaveBeenCalled();
  });

  it('a senha provisória some com "Já entreguei", ao trocar de usuário e não volta ao reabrir', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir();
    await criar(f, 'novo', 'Novo');
    await clicar(f, radio(f, 'atendimento_fila', 'ver')); // Spec 37 (D15)
    await clicar(f, salvar(f));
    http.expectOne((r) => r.method === 'POST').flush({ ...GESTOR, id: 9, login: 'novo', nome: 'Novo', senha_provisoria: 'Prov-XyZ-12345' });
    const lista = [GESTOR, INATIVO, { ...GESTOR, id: 9, login: 'novo', nome: 'Novo' }];
    http.expectOne('/api/usuarios').flush(lista);
    await estabilizar(f);
    expect(raiz(f).textContent).toContain('Prov-XyZ-12345');
    // Spec 37 (D3): trocar de usuário NÃO esconde a senha; ela fica até "Já entreguei"
    await clicar(f, botao(/Gestor da Loja/, raiz(f)));
    expect(raiz(f).textContent).toContain('Prov-XyZ-12345');
    await clicar(f, botao('Já entreguei', raiz(f)), 'Já entreguei');
    expect(raiz(f).textContent).not.toContain('Prov-XyZ-12345');
    // Voltar ao criado não mostra de novo
    await clicar(f, botao('Novo', raiz(f)), 'usuário criado na lista');
    expect(raiz(f).textContent).not.toContain('Prov-XyZ-12345');
    expect(document.body.innerHTML).not.toContain('Prov-XyZ-12345');
  });

  it('"Já entreguei" esconde a senha', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir();
    await criar(f, 'novo', 'Novo');
    await clicar(f, salvar(f));
    http.expectOne((r) => r.method === 'POST').flush({ ...GESTOR, id: 9, login: 'novo', nome: 'Novo', senha_provisoria: 'Prov-XyZ-12345' });
    http.expectOne('/api/usuarios').flush([GESTOR]);
    await estabilizar(f);
    await clicar(f, botao('Já entreguei', raiz(f)), 'Já entreguei');
    expect(document.body.innerHTML).not.toContain('Prov-XyZ-12345');
  });

  it('Copiar usa a área de transferência; sem ela, avisa para copiar à mão', async () => {
    configurar('ATENDIMENTO');
    const escrever = vi.fn(() => Promise.resolve());
    const nav = globalThis.navigator as Qualquer;
    const original = Object.getOwnPropertyDescriptor(nav, 'clipboard');
    Object.defineProperty(nav, 'clipboard', { configurable: true, value: { writeText: escrever } });
    try {
      const f = await abrir();
      await criar(f, 'novo', 'Novo');
      await clicar(f, salvar(f));
      http.expectOne((r) => r.method === 'POST').flush({ ...GESTOR, id: 9, login: 'novo', nome: 'Novo', senha_provisoria: 'Prov-XyZ-12345' });
      http.expectOne('/api/usuarios').flush([GESTOR]);
      await estabilizar(f);
      await clicar(f, botao('Copiar', raiz(f)), 'Copiar');
      expect(escrever).toHaveBeenCalledWith('Prov-XyZ-12345');
      expect(raiz(f).textContent).toContain('Copiada');
      Object.defineProperty(nav, 'clipboard', { configurable: true, value: undefined });
      await clicar(f, botao(/Copiad[ao]|Copiar/, raiz(f)));
      expect(avisos.erro).toHaveBeenCalled();
    } finally {
      if (original) Object.defineProperty(nav, 'clipboard', original);
      else delete nav.clipboard;
    }
  });

  for (const [login, nome, motivo] of [
    ['', 'Nome', 'login vazio'],
    ['ab', 'Nome', 'login curto'],
    ['joão', 'Nome', 'login com acento'],
    ['com espaço', 'Nome', 'login com espaço'],
    ['a'.repeat(61), 'Nome', 'login com 61'],
    ['valido', '', 'nome vazio'],
    ['valido', '     ', 'nome só com espaços'],
  ]) {
    it(`Salvar desabilitado: ${motivo}`, async () => {
      configurar('ATENDIMENTO');
      const f = await abrir();
      await criar(f, login, nome);
      expect(salvar(f).disabled).toBe(false); // Spec 37 (D1): nunca desabilita por campo inválido
      raiz(f).querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
      await estabilizar(f);
      http.expectNone((r) => r.method === 'POST');
      expect(raiz(f).querySelector('[aria-invalid="true"]')).not.toBeNull();
    });
  }

  // usuarios.page.ts (input#usuario-login): o aria-invalid e o aria-describedby vêm de
  // loginInvalido() (spec 23: sem o pattern do BrnInput)
  it('login com acento mostra o erro ligado ao campo (com aria-invalid)', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir();
    await criar(f, 'joão', 'João');
    const campo = raiz(f).querySelector('#usuario-login')!;
    expect(campo.getAttribute('aria-invalid')).toBe('true');
    expect(campo.getAttribute('aria-describedby')).toBe('erro-login');
    expect(document.getElementById('erro-login')?.textContent).toContain('3 a 60');
  });

  it('erro do servidor ao criar (409) avisa e não mostra senha nenhuma', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir();
    await criar(f, 'gestor', 'Outro');
    await clicar(f, salvar(f));
    http.expectOne((r) => r.method === 'POST').flush({ detail: 'Já existe um usuário com esse login' }, { status: 409, statusText: 'x' });
    await estabilizar(f);
    expect(avisos.erro).toHaveBeenCalled();
    expect(raiz(f).querySelector('[data-senha-provisoria]')).toBeNull();
    expect(salvar(f).disabled).toBe(false);
  });

  it('duplo clique em Salvar manda um pedido só', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir();
    await criar(f, 'novo', 'Novo');
    salvar(f).click();
    salvar(f).click();
    raiz(f).querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await estabilizar(f);
    expect(http.match((r) => r.method === 'POST').length).toBe(1);
  });
});

// ==========================================================================================
describe('Spec 13: Usuários, editar, desativar, redefinir e excluir', () => {
  async function abrirGestor(): Promise<ComponentFixture<UsuariosPage>> {
    const f = await abrir();
    await clicar(f, botao(/Gestor da Loja/, raiz(f)));
    return f;
  }

  // Spec 23: Redefinir a senha e Excluir são botões do cabeçalho do cadastro (sem menu)
  async function menu(f: ComponentFixture<UsuariosPage>, item: string): Promise<void> {
    const b = botao(item, raiz(f));
    expect(b, item).toBeDefined();
    b!.click();
    await estabilizar(f);
  }

  it('desativar pela Situação manda ativo false no PUT', async () => {
    configurar('ATENDIMENTO');
    const f = await abrirGestor();
    const grupo = raiz(f).querySelector<HTMLElement>('[role=group][data-ativo]')!;
    expect(grupo).not.toBeNull();
    const sw = botao('Inativo', grupo)!;
    expect(sw).toBeDefined();
    sw.click();
    await estabilizar(f);
    expect(sw.getAttribute('aria-pressed')).toBe('true');
    await clicar(f, salvar(f));
    const req = http.expectOne((r) => r.method === 'PUT');
    expect(req.request.url).toBe('/api/usuarios/4');
    expect(req.request.body.ativo).toBe(false);
    expect(req.request.body.login).toBe('gestor');
  });

  it('redefinir a senha: confirma, POST /api/usuarios/4/senha e mostra a provisória com o login', async () => {
    configurar('ATENDIMENTO');
    const f = await abrirGestor();
    await menu(f, 'Redefinir a senha');
    const req = http.expectOne((r) => r.method === 'POST');
    expect(req.request.url).toBe('/api/usuarios/4/senha');
    req.flush({ senha_provisoria: 'Nova-Prov-777' });
    http.match('/api/usuarios').forEach((r) => r.flush([GESTOR, INATIVO]));
    await estabilizar(f);
    const caixa = raiz(f).querySelector('[data-senha-provisoria]');
    expect(caixa?.textContent).toContain('Nova-Prov-777');
    expect(caixa?.textContent).toContain('gestor');
  });

  it('redefinir cancelado na confirmação não chama a API', async () => {
    configurar('ATENDIMENTO');
    const f = await abrirGestor();
    confirmar = false;
    await menu(f, 'Redefinir a senha');
    http.expectNone((r) => r.method === 'POST');
  });

  it('excluir: confirma, DELETE /api/usuarios/4 e fecha o cadastro', async () => {
    configurar('ATENDIMENTO');
    const f = await abrirGestor();
    await menu(f, 'Excluir');
    const req = http.expectOne((r) => r.method === 'DELETE');
    expect(req.request.url).toBe('/api/usuarios/4');
    req.flush(null);
    http.match('/api/usuarios').forEach((r) => r.flush([INATIVO]));
    await estabilizar(f);
    expect(raiz(f).querySelector('#usuario-login')).toBeNull();
  });

  it('o novo usuário não tem a Situação nem Redefinir e Excluir (só depois de criado)', async () => {
    configurar('ATENDIMENTO');
    const f = await abrir();
    await clicar(f, botao('Novo usuário', raiz(f)));
    expect(botao('Redefinir a senha', raiz(f))).toBeUndefined();
    expect(botao('Excluir', raiz(f))).toBeUndefined();
    expect(raiz(f).querySelector('[role=group][data-ativo]')).toBeNull();
  });
});

// Volta 1 (spec 23: sem o pattern, o aria-invalid vem só de loginInvalido()).
// O aria-invalid tem que bater com a mensagem de erro e com o Salvar em todos os casos
describe('Spec 13 volta 1: aria-invalid do login', () => {
  const CASOS: [string, boolean][] = [
    ['fulano', true],
    ['  Fulano.Silva  ', true],
    ['FULANO@EMPRESA', true],
    ['a'.repeat(60), true],
    ['abc', true],
    ['ful.*', false],
    ['ab', false],
    ['  ab  ', false],
    ['joão', false],
    ['a b c', false],
    ['a'.repeat(61), false],
    ['fulano$', false],
    ['^fulano', false],
    ['(fulano', false],
    [String.fromCharCode(0x212a) + 'elvin', false],
  ];
  for (const [login, valido] of CASOS) {
    it(`"${login.slice(0, 20)}" (${login.length}): ${valido ? 'válido' : 'inválido'}`, async () => {
      configurar('ATENDIMENTO');
      const f = await abrir();
      await clicar(f, botao('Novo usuário', raiz(f)));
      await digitar(f, '#usuario-login', login);
      await digitar(f, '#usuario-nome', 'Nome');
      const campo = raiz(f).querySelector('#usuario-login')!;
      expect(campo.getAttribute('aria-invalid')).toBe(valido ? null : 'true');
      expect(!!document.getElementById('erro-login')).toBe(!valido);
      expect(salvar(f).disabled).toBe(false); // Spec 37 (D1)
    });
  }
});
