// Spec P, P4 no front: a tela Equipe da clínica (CAP.21 e CAP.22, D16): lista, convidar com os perfis prontos, mudar o perfil, desativar e a senha nova mostrada uma vez com "Copiar".
// Spec E (CAE.12): o convite é por e-mail ("Convite enviado para ..."), com "Convite pendente", "Reenviar convite" e "Cancelar convite" na linha de quem ainda não entrou.
// Componentes reais, API simulada, dados sintéticos (example.com).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { EuService } from '../core/eu.service';
import { estabilizar, texto, usuario } from '../test/spec40';
import { EquipePage } from './equipe.page';
import { mensagemDaEquipe } from './equipe.service';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';

@Component({ template: '' })
class VazioDaEquipe {}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'esperando', 'equipe', 'conta'],
};

const PESSOAS = [
  {
    id: 4,
    nome: 'Bia Responsável',
    login: 'bia@example.com',
    perfil: 'responsavel',
    ativo: true,
    ultimo_login_em: '2026-10-14T09:00:00',
  },
  {
    id: 7,
    nome: 'Rita Recepção',
    login: 'rita@example.com',
    perfil: 'recepcao',
    ativo: true,
    ultimo_login_em: null,
  },
  {
    id: 8,
    nome: 'Gil Gestão',
    login: 'gil@example.com',
    perfil: 'gestao',
    ativo: false,
    ultimo_login_em: '2026-10-01T09:00:00',
  },
];

// Spec E: quem ainda não abriu o link do convite
const PENDENTE = {
  id: 9,
  nome: 'Paula Pendente',
  login: 'paula.pendente@example.com',
  perfil: 'recepcao',
  ativo: true,
  ultimo_login_em: null,
  convite_pendente: true,
  convite_expira_em: new Date(Date.now() + 48 * 3_600_000).toISOString(),
};
const COM_PENDENTE = [...PESSOAS, PENDENTE];

let http: HttpTestingController;
let escrever: ReturnType<typeof vi.fn>;

async function abrir(painel: PainelDoCliente = PAINEL, pessoas: object[] | 'falha' = PESSOAS) {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDaEquipe }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
  TestBed.inject(EuService).eu.set(usuario({ cliente_equipe: 'editar' }, 'ATENDIMENTO'));
  const fixture = TestBed.createComponent(EquipePage);
  fixture.detectChanges();
  const lista = http.expectOne('/api/cliente/usuarios');
  if (pessoas === 'falha')
    lista.flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
  else lista.flush(pessoas);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

function digitar(el: HTMLElement, seletor: string, valor: string): void {
  const campo = el.querySelector(seletor) as HTMLInputElement;
  campo.value = valor;
  campo.dispatchEvent(new Event('input', { bubbles: true }));
}

// W3: o formulário de convite abre pelo botão "Convidar pessoa"
async function abrirOConvite(el: HTMLElement, fixture: ComponentFixture<EquipePage>): Promise<void> {
  (el.querySelector('[data-abrir-convite]') as HTMLButtonElement).click();
  await estabilizar(fixture);
}

beforeEach(() => {
  escrever = vi.fn(() => Promise.resolve());
  Object.defineProperty(navigator, 'clipboard', {
    value: { writeText: escrever },
    configurable: true,
  });
});
afterEach(() => localStorage.clear());

describe('CAP.21 e CAP.22: a tela Equipe', () => {
  it('lista as pessoas com o perfil na língua da clínica, o estado e o último acesso', async () => {
    const { el, fixture } = await abrir();
    const linhas = el.querySelectorAll('[data-pessoa]');
    expect(linhas).toHaveLength(3);
    expect(texto(el.querySelector('[data-pessoa="7"] [data-perfil]'))).toBe('Recepção');
    expect(texto(el.querySelector('[data-pessoa="8"] [data-perfil]'))).toBe('Gestão');
    expect(texto(el.querySelector('[data-pessoa="4"] [data-perfil]'))).toBe('Responsável');
    expect(el.querySelector('[data-pessoa="8"] [data-desativada]')).not.toBeNull();
    expect(texto(el.querySelector('[data-pessoa="7"] [data-ultimo-acesso]'))).toBe(
      'Ainda não entrou',
    );
    // nunca a grade de funções nem nome técnico
    expect(texto(el)).not.toMatch(/atendimento_|cliente_|técnic|permiss|função/i);
    fixture.destroy();
  });

  it('CAU5.21.3: sem "Desativar" para a única pessoa responsável (pode_desativar falso); o resto da lista mantém o botão', async () => {
    // Quem olha pelo "ver como" não é o responsável: o botão só some pelo que o servidor diz
    const ver = { ...PAINEL, ver_como: { modo: 'editar' as const } };
    const lista = PESSOAS.map((p) => ({ ...p, pode_desativar: p.id === 7 }));
    const { el, fixture } = await abrir(ver, lista);
    expect(el.querySelector('[data-pessoa="4"] [data-desativar]')).toBeNull();
    expect(el.querySelector('[data-pessoa="7"] [data-desativar]')).not.toBeNull();
    // o servidor não mandou o campo (versão antiga): o botão fica como era
    fixture.destroy();
    TestBed.resetTestingModule();
    const antigo = await abrir(ver, PESSOAS);
    expect(antigo.el.querySelector('[data-pessoa="7"] [data-desativar]')).not.toBeNull();
    antigo.fixture.destroy();
  });

  it('você mesmo não tem botão de desativar nem de senha nova', async () => {
    const { el, fixture } = await abrir();
    expect(el.querySelector('[data-pessoa="4"] [data-voce]')).not.toBeNull();
    expect(el.querySelector('[data-pessoa="4"] [data-desativar]')).toBeNull();
    expect(el.querySelector('[data-pessoa="4"] [data-senha-nova]')).toBeNull();
    expect(el.querySelector('[data-pessoa="7"] [data-desativar]')).not.toBeNull();
    fixture.destroy();
  });

  it('CAE.12: convidar manda nome, e-mail e perfil e mostra "Convite enviado para <e-mail>", sem senha nenhuma', async () => {
    const { el, fixture } = await abrir();
    await abrirOConvite(el, fixture);
    digitar(el, '#equipe-nome', 'Paula Nova');
    digitar(el, '#equipe-email', 'paula@example.com');
    (el.querySelector('[data-perfil-opcao="gestao"] input') as HTMLInputElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-convidar-enviar]') as HTMLButtonElement).click();
    const pedido = http.expectOne('/api/cliente/usuarios');
    expect(pedido.request.method).toBe('POST');
    expect(pedido.request.body).toEqual({
      nome: 'Paula Nova',
      email: 'paula@example.com',
      perfil: 'gestao',
    });
    pedido.flush({ email: 'paula@example.com', enviado: true });
    http.expectOne('/api/cliente/usuarios').flush(PESSOAS);
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-convite-enviado] h2'))).toBe(
      'Convite enviado para paula@example.com',
    );
    expect(texto(el.querySelector('[data-convite-enviado]'))).toContain('72 horas');
    // nenhuma senha, nem botão de copiar
    expect(el.querySelector('[data-senha-temporaria]')).toBeNull();
    expect(el.querySelector('[data-senha]')).toBeNull();
    expect(el.querySelector('[data-copiar]')).toBeNull();
    expect(texto(el)).not.toMatch(/senha provisória|senha temporária/i);
    // o formulário fecha e volta ao começo
    expect(el.querySelector('#equipe-nome')).toBeNull();
    await abrirOConvite(el, fixture);
    expect((el.querySelector('#equipe-nome') as HTMLInputElement).value).toBe('');
    // "entendi" tira o aviso
    (el.querySelector('[data-entendi]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-convite-enviado]')).toBeNull();
    fixture.destroy();
  });

  it('CAE.12: quem não entrou mostra "Convite pendente" com Reenviar e Cancelar, sem Desativar nem Gerar senha nova', async () => {
    const { el, fixture } = await abrir(PAINEL, COM_PENDENTE);
    const rita = el.querySelector('[data-pessoa="9"]')!;
    expect(texto(rita.querySelector('[data-convite-pendente]'))).toBe('Convite pendente');
    expect(texto(rita.querySelector('[data-reenviar-convite]'))).toBe('Reenviar convite');
    expect(texto(rita.querySelector('[data-cancelar-convite-da-pessoa]'))).toBe(
      'Cancelar convite',
    );
    expect(rita.querySelector('[data-desativar]')).toBeNull();
    expect(rita.querySelector('[data-senha-nova]')).toBeNull();
    // quem já entrou não tem nada de convite
    const bia = el.querySelector('[data-pessoa="4"]')!;
    expect(bia.querySelector('[data-convite-pendente]')).toBeNull();
    expect(el.querySelector('[data-pessoa="8"] [data-convite-pendente]')).toBeNull();
    expect(el.querySelector('[data-pessoa="8"] [data-reenviar-convite]')).toBeNull();
    fixture.destroy();
  });

  it('CAE.12: convite vencido se chama "Convite vencido" e continua com Reenviar e Cancelar', async () => {
    const vencida = {
      ...PENDENTE,
      convite_expira_em: new Date(Date.now() - 3_600_000).toISOString(),
    };
    const { el, fixture } = await abrir(PAINEL, [...PESSOAS, vencida]);
    const rita = el.querySelector('[data-pessoa="9"]')!;
    expect(texto(rita.querySelector('[data-convite-pendente]'))).toBe('Convite vencido');
    expect(rita.querySelector('[data-reenviar-convite]')).not.toBeNull();
    expect(rita.querySelector('[data-cancelar-convite-da-pessoa]')).not.toBeNull();
    fixture.destroy();
  });

  it('CAE.12: Reenviar convite chama a rota do convite e diz "Convite reenviado para <e-mail>"', async () => {
    const { el, fixture } = await abrir(PAINEL, COM_PENDENTE);
    (el.querySelector('[data-pessoa="9"] [data-reenviar-convite]') as HTMLButtonElement).click();
    const pedido = http.expectOne('/api/cliente/usuarios/9/convite');
    expect(pedido.request.method).toBe('POST');
    pedido.flush({ email: 'paula.pendente@example.com', enviado: true });
    http.expectOne('/api/cliente/usuarios').flush(COM_PENDENTE);
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-convite-enviado] h2'))).toBe(
      'Convite reenviado para paula.pendente@example.com',
    );
    fixture.destroy();
  });

  it('CAE.12: Cancelar convite chama DELETE e relê a lista', async () => {
    const { el, fixture } = await abrir(PAINEL, COM_PENDENTE);
    (el.querySelector('[data-pessoa="9"] [data-cancelar-convite-da-pessoa]') as HTMLButtonElement).click();
    const pedido = http.expectOne('/api/cliente/usuarios/9/convite');
    expect(pedido.request.method).toBe('DELETE');
    pedido.flush({ ok: true });
    http.expectOne('/api/cliente/usuarios').flush(PESSOAS);
    await estabilizar(fixture);
    expect(el.querySelector('[data-pessoa="9"]')).toBeNull();
    fixture.destroy();
  });

  it('CAE.12: e-mail fora do ar no convite ou no reenvio diz para tentar de novo, e nada de senha', async () => {
    const { el, fixture } = await abrir(PAINEL, COM_PENDENTE);
    await abrirOConvite(el, fixture);
    digitar(el, '#equipe-nome', 'Paula');
    digitar(el, '#equipe-email', 'paula@example.com');
    await estabilizar(fixture);
    (el.querySelector('[data-convidar-enviar]') as HTMLButtonElement).click();
    http
      .expectOne('/api/cliente/usuarios')
      .flush({ detail: 'email_indisponivel' }, { status: 503, statusText: 'Service Unavailable' });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="convite"]'))).toContain('Tente de novo');
    expect(texto(el)).not.toContain('email_indisponivel');
    expect(el.querySelector('[data-convite-enviado]')).toBeNull();
    (el.querySelector('[data-cancelar-convite]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-pessoa="9"] [data-reenviar-convite]') as HTMLButtonElement).click();
    http
      .expectOne('/api/cliente/usuarios/9/convite')
      .flush({ detail: 'email_indisponivel' }, { status: 503, statusText: 'Service Unavailable' });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="equipe"]'))).toContain('Tente de novo');
    expect(el.querySelector('[data-convite-enviado]')).toBeNull();
    fixture.destroy();
  });

  it('CAW1.11: e-mail ruim mostra "Confira o e-mail" ao sair do campo; o botão fica ativo, leva o foco ao campo e nada é enviado', async () => {
    const { el, fixture } = await abrir();
    document.body.appendChild(el);
    await abrirOConvite(el, fixture);
    const botao = el.querySelector('[data-convidar-enviar]') as HTMLButtonElement;
    expect(botao.disabled).toBe(false);
    digitar(el, '#equipe-nome', 'Paula');
    digitar(el, '#equipe-email', 'sem-arroba');
    (el.querySelector('#equipe-email') as HTMLInputElement).dispatchEvent(new Event('blur'));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro-email]'))).toContain('Confira o e-mail');
    botao.click();
    await estabilizar(fixture);
    expect(document.activeElement).toBe(el.querySelector('#equipe-email'));
    http.expectNone('/api/cliente/usuarios');
    el.remove();
    fixture.destroy();
  });

  it('o limite de pessoas, o e-mail repetido e o acesso acima do seu viram frases claras', async () => {
    const { el, fixture } = await abrir();
    await abrirOConvite(el, fixture);
    digitar(el, '#equipe-nome', 'Paula');
    digitar(el, '#equipe-email', 'paula@example.com');
    await estabilizar(fixture);
    (el.querySelector('[data-convidar-enviar]') as HTMLButtonElement).click();
    http
      .expectOne('/api/cliente/usuarios')
      .flush({ detail: 'limite_de_usuarios' }, { status: 409, statusText: 'Conflict' });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="convite"]'))).toContain('limite de pessoas');
    expect(texto(el)).not.toContain('limite_de_usuarios');
    expect(el.querySelector('[data-senha-temporaria]')).toBeNull();
    fixture.destroy();
    expect(mensagemDaEquipe(503, 'email_indisponivel')).toContain('Tente de novo');
    expect(mensagemDaEquipe(429, 'x')).toContain('Espere um pouco');
    expect(mensagemDaEquipe(409, 'email_ja_tem_conta')).toBe(
      'Esse e-mail já tem conta no Deu Retorno. Use outro e-mail.',
    );
    expect(mensagemDaEquipe(503, 'convite_pendente_sem_envio')).toContain('Reenviar convite');
    expect(mensagemDaEquipe(409, 'convite_pendente')).toContain('Reenvie o convite');
    expect(mensagemDaEquipe(409, 'Já existe um usuário com esse login')).toContain('e-mail');
    expect(mensagemDaEquipe(403, 'perfil_acima_do_seu')).toContain('acesso maior');
    expect(mensagemDaEquipe(409, 'ultimo_responsavel')).toContain('pelo menos um responsável');
    expect(mensagemDaEquipe(500, 'x')).toBeNull();
  });

  it('mudar o perfil manda só o perfil; desativar pede confirmação e manda ativo falso', async () => {
    const { el, fixture } = await abrir();
    const select = el.querySelector('[data-pessoa="7"] [data-trocar-perfil]') as HTMLSelectElement;
    select.value = 'gestao';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    const mudou = http.expectOne('/api/cliente/usuarios/7');
    expect(mudou.request.method).toBe('PUT');
    expect(mudou.request.body).toEqual({ perfil: 'gestao' });
    mudou.flush({ ...PESSOAS[1], perfil: 'gestao' });
    http.expectOne('/api/cliente/usuarios').flush(PESSOAS);
    await estabilizar(fixture);

    (el.querySelector('[data-pessoa="7"] [data-desativar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectNone('/api/cliente/usuarios/7');
    expect(texto(el.querySelector('[data-confirmacao]'))).toContain('Desativar Rita Recepção');
    (el.querySelector('[data-confirmar-desativar]') as HTMLButtonElement).click();
    const desativou = http.expectOne('/api/cliente/usuarios/7');
    expect(desativou.request.body).toEqual({ ativo: false });
    desativou.flush({ ...PESSOAS[1], ativo: false });
    http.expectOne('/api/cliente/usuarios').flush(PESSOAS);
    await estabilizar(fixture);
    fixture.destroy();
  });

  it('cancelar a confirmação não manda nada', async () => {
    const { el, fixture } = await abrir();
    (el.querySelector('[data-pessoa="7"] [data-desativar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-cancelar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-confirmacao]')).toBeNull();
    http.expectNone('/api/cliente/usuarios/7');
    fixture.destroy();
  });

  it('a senha nova também aparece uma vez, com o nome de quem é', async () => {
    const { el, fixture } = await abrir();
    (el.querySelector('[data-pessoa="7"] [data-senha-nova]') as HTMLButtonElement).click();
    const pedido = http.expectOne('/api/cliente/usuarios/7/senha');
    expect(pedido.request.method).toBe('POST');
    pedido.flush({ senha_temporaria: 'Outra-Senha-456' });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-senha-temporaria] h2'))).toContain(
      'Senha nova de Rita Recepção',
    );
    expect(texto(el.querySelector('[data-senha]'))).toBe('Outra-Senha-456');
    fixture.destroy();
  });

  it('sair da tela apaga a senha: ela não fica em nenhum lugar', async () => {
    const { el, fixture } = await abrir();
    (el.querySelector('[data-pessoa="7"] [data-senha-nova]') as HTMLButtonElement).click();
    http.expectOne('/api/cliente/usuarios/7/senha').flush({ senha_temporaria: 'Outra-Senha-456' });
    await estabilizar(fixture);
    fixture.destroy();
    expect(JSON.stringify(Object.entries(localStorage))).not.toContain('Outra-Senha-456');
    expect(JSON.stringify(Object.entries(sessionStorage))).not.toContain('Outra-Senha-456');
  });

  it('quando a cópia não é possível, avisa e deixa a senha na tela para copiar à mão', async () => {
    Object.defineProperty(navigator, 'clipboard', { value: undefined, configurable: true });
    const { el, fixture } = await abrir();
    (el.querySelector('[data-pessoa="7"] [data-senha-nova]') as HTMLButtonElement).click();
    http.expectOne('/api/cliente/usuarios/7/senha').flush({ senha_temporaria: 'Outra-Senha-456' });
    await estabilizar(fixture);
    (el.querySelector('[data-copiar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-erro="copia"]')).not.toBeNull();
    expect(texto(el.querySelector('[data-senha]'))).toBe('Outra-Senha-456');
    fixture.destroy();
  });

  it('um erro do servidor ao desativar aparece e a lista é relida', async () => {
    const { el, fixture } = await abrir();
    (el.querySelector('[data-pessoa="7"] [data-desativar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-confirmar-desativar]') as HTMLButtonElement).click();
    http
      .expectOne('/api/cliente/usuarios/7')
      .flush({ detail: 'ultimo_responsavel' }, { status: 409, statusText: 'Conflict' });
    http.expectOne('/api/cliente/usuarios').flush(PESSOAS);
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="equipe"]'))).toContain('pelo menos um responsável');
    fixture.destroy();
  });

  it('a equipe da operação em acesso "ver" só lê: sem convite e sem botões', async () => {
    const { el, fixture } = await abrir({ ...PAINEL, ver_como: { modo: 'ver' } });
    expect(el.querySelectorAll('[data-pessoa]')).toHaveLength(3);
    expect(el.querySelector('[data-convidar]')).toBeNull();
    expect(el.querySelector('[data-abrir-convite]')).toBeNull();
    expect(el.querySelector('[data-desativar]')).toBeNull();
    expect(el.querySelector('[data-senha-nova]')).toBeNull();
    fixture.destroy();
  });

  it('W3 item 4 (Equipe): subtítulo novo, nome e etiquetas na mesma linha, convite fechado até "Convidar pessoa"', async () => {
    const { el, fixture } = await abrir();
    expect(texto(el.querySelector('[data-explicacao]'))).toBe(
      'Quem pode usar o painel. Cada pessoa recebe um convite por e-mail e escolhe a própria senha.',
    );
    const linha = el.querySelector('[data-pessoa="4"] [data-nome-e-etiquetas]')!;
    expect(linha.querySelector('[data-nome]')).not.toBeNull();
    expect(linha.querySelector('[data-perfil]')).not.toBeNull();
    expect(linha.querySelector('[data-voce]')).not.toBeNull();
    // o e-mail fica abaixo, fora da linha do nome
    expect(linha.querySelector('[data-login]')).toBeNull();
    expect(el.querySelector('[data-convidar]')).toBeNull();
    expect(texto(el.querySelector('[data-abrir-convite]'))).toBe('Convidar pessoa');
    fixture.destroy();
  });

  it('o convite abre em uma coluna, com Recepção e Gestão como dois cartões clicáveis e o texto de como a pessoa entra', async () => {
    const { el, fixture } = await abrir();
    await abrirOConvite(el, fixture);
    // o botão que abriu sai: um botão principal por tela
    expect(el.querySelector('[data-abrir-convite]')).toBeNull();
    const cartoes = el.querySelectorAll('label[data-perfil-opcao]');
    expect(Array.from(cartoes).map((c) => c.getAttribute('data-perfil-opcao'))).toEqual([
      'recepcao',
      'gestao',
    ]);
    expect(texto(cartoes[0])).toContain('Recepção');
    expect(texto(cartoes[1])).toContain('Gestão');
    expect(texto(el.querySelector('[data-explicacao-convite]'))).toContain('e-mail com um link');
    expect(texto(el.querySelector('[data-explicacao-convite]'))).not.toContain('provisória');
    // clicar no cartão marca o perfil
    (cartoes[1] as HTMLElement).click();
    await estabilizar(fixture);
    expect((cartoes[1].querySelector('input') as HTMLInputElement).checked).toBe(true);
    expect(cartoes[1].classList.contains('cliente-perfil--escolhido')).toBe(true);
    // cancelar fecha o convite e traz o botão de volta
    (el.querySelector('[data-cancelar-convite]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-convidar]')).toBeNull();
    expect(el.querySelector('[data-abrir-convite]')).not.toBeNull();
    fixture.destroy();
  });

  it('se a lista falha, avisa sem quebrar a tela', async () => {
    const { el, fixture } = await abrir(PAINEL, 'falha');
    expect(el.querySelector('[data-indisponivel]')).not.toBeNull();
    fixture.destroy();
  });
});
