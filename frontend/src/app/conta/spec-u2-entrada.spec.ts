// Spec U, U2: a marca nas telas de entrada (CAU2.1), as telas da ativação na moldura da marca sem otz- (CAU2.3) e as máscaras e erros de CNPJ/CPF e WhatsApp no formulário
// (CAU2.4, CAU2.5). API simulada; dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, Router } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { ARQUIVO_EXISTE, MarcaService } from '../core/marca.service';
import { EntrarPage } from '../entrar/entrar.page';
import { SemAcessoPage } from '../senha/sem-acesso.page';
import { SenhaPage } from '../senha/senha.page';
import { AguardandoPage } from './aguardando.page';
import { AtivacaoPage } from './ativacao.page';
import { GooglePage } from './google.page';
import { SenhaDaContaPage } from './senha-da-conta.page';
import { VerificarPage } from './verificar.page';

@Component({ template: 'destino' })
class Destino {}

const ACEITES = [{ documento: 'contrato-de-servico', titulo: 'Contrato de serviço', versao: '1' }];
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
let http: HttpTestingController;

function preparar(): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'login', component: Destino }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: ARQUIVO_EXISTE, useValue: () => Promise.resolve(false) },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  localStorage.clear();
  document.title = '';
});

describe('CAU2.1 nome da marca nas telas de entrada', () => {
  for (const [tela, perfil, esperado] of [
    ['entrar', 'ATENDIMENTO', 'Deu Retorno'],
    ['entrar', 'PESSOAL', 'Assistente'],
    ['senha', 'ATENDIMENTO', 'Deu Retorno'],
    ['senha', 'PESSOAL', 'Assistente'],
    ['sem-acesso', 'ATENDIMENTO', 'Deu Retorno'],
    ['sem-acesso', 'PESSOAL', 'Assistente'],
  ] as const) {
    it(`${tela} no ${perfil} mostra "${esperado}"`, () => {
      preparar();
      TestBed.inject(MarcaService).definir(perfil);
      const f = TestBed.createComponent<unknown>((tela === 'entrar' ? EntrarPage : tela === 'senha' ? SenhaPage : SemAcessoPage) as never);
      f.detectChanges();
      expect(texto((f.nativeElement as HTMLElement).querySelector('[data-marca]'))).toBe(esperado);
      f.destroy();
      http.match(() => true);
    });
  }

  it('o MarcaService não mexe no título da aba (W1, D12: o TituloDaPagina põe "<Tela> · Deu Retorno")', () => {
    preparar();
    document.title = 'Assistente - Painel';
    TestBed.inject(MarcaService).definir('PESSOAL');
    expect(document.title).toBe('Assistente - Painel');
    TestBed.inject(MarcaService).definir('ATENDIMENTO');
    expect(document.title).toBe('Assistente - Painel');
  });
});

describe('CAU2.3 telas da ativação na moldura da marca', () => {
  function sem_otz(el: HTMLElement) {
    expect(el.querySelector('app-moldura-de-entrada')).not.toBeNull();
    expect(el.querySelector('app-tela-entrada')).toBeNull();
    expect(el.innerHTML).not.toMatch(/otz-/);
    expect(el.querySelectorAll('h1').length).toBe(1);
  }

  it('aguardando: um só botão principal de largura cheia e "Sair" é link', () => {
    preparar();
    const f = TestBed.createComponent(AguardandoPage);
    f.detectChanges();
    http.expectOne('/api/conta/situacao').flush({ situacao: 'pendente', formulario: 'nenhum', aceites_pendentes: [] });
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    sem_otz(el);
    expect(el.querySelectorAll('.dr-botao').length).toBe(1);
    expect(el.querySelector('[data-preencher]')?.classList.contains('dr-botao')).toBe(true);
    const sair = el.querySelector('[data-sair]')!;
    expect(sair.tagName).toBe('A');
    expect(sair.classList.contains('dr-botao')).toBe(false);
    expect(el.querySelectorAll('app-passos-do-cadastro li').length).toBe(3);
  });

  it('aguardando enviado: só o link Sair', () => {
    preparar();
    const f = TestBed.createComponent(AguardandoPage);
    f.detectChanges();
    http.expectOne('/api/conta/situacao').flush({ situacao: 'pendente', formulario: 'enviado', aceites_pendentes: [] });
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelectorAll('.dr-botao').length).toBe(0);
    expect((f.nativeElement as HTMLElement).querySelector('[data-sair]')).not.toBeNull();
  });

  it('ativacao, verificar, senha-da-conta e google', () => {
    preparar();
    const a = TestBed.createComponent(AtivacaoPage);
    a.detectChanges();
    http.expectOne('/api/conta/ativacao').flush({ estado: 'nenhum', versao_do_formulario: 1, enviado_em: null, atualizado_em: null, respostas: {}, aceites_do_envio: ACEITES });
    a.detectChanges();
    sem_otz(a.nativeElement);
    const v = TestBed.createComponent(VerificarPage);
    v.detectChanges();
    sem_otz(v.nativeElement);
    const s = TestBed.createComponent(SenhaDaContaPage);
    s.detectChanges();
    sem_otz(s.nativeElement);
    const g = TestBed.createComponent(GooglePage);
    g.detectChanges();
    sem_otz(g.nativeElement);
    http.match(() => true);
  });
});

describe('CAU2.4 e CAU2.5 campos do formulário de ativação', () => {
  function abrir() {
    preparar();
    const f = TestBed.createComponent(AtivacaoPage);
    f.detectChanges();
    http.expectOne('/api/conta/ativacao').flush({ estado: 'nenhum', versao_do_formulario: 1, enviado_em: null, atualizado_em: null, respostas: {}, aceites_do_envio: ACEITES });
    f.detectChanges();
    return f;
  }
  const campo = (f: { nativeElement: HTMLElement }, nome: string) => f.nativeElement.querySelector<HTMLInputElement>(`[data-campo="${nome}"]`)!;
  function digitar(f: { nativeElement: HTMLElement }, nome: string, valor: string) {
    const c = campo(f, nome);
    c.value = valor;
    c.dispatchEvent(new Event(c.tagName === 'SELECT' ? 'change' : 'input'));
  }
  const submeter = (f: { nativeElement: HTMLElement; detectChanges(): void }) => {
    f.nativeElement.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
  };
  // Spec Q2 (C12): o horário vem dos dias e das horas, não de um texto livre
  function marcarSegunda(f: { nativeElement: HTMLElement }) {
    const dia = f.nativeElement.querySelector<HTMLInputElement>('[data-dia="0"]')!;
    dia.checked = true;
    dia.dispatchEvent(new Event('change'));
  }
  function preencherPasso1(f: { nativeElement: HTMLElement }, documento: string) {
    digitar(f, 'nome_da_clinica', 'Clínica Aurora');
    digitar(f, 'razao_social', 'Aurora Ltda');
    digitar(f, 'documento', documento);
    digitar(f, 'cidade', 'Cidade de Teste');
  }

  it('o documento tem máscara, limite e teclado de texto; letras do CNPJ novo ficam em maiúsculas', () => {
    const f = abrir();
    const c = campo(f, 'documento');
    expect(c.getAttribute('maxlength')).toBe('18');
    expect(c.getAttribute('inputmode')).toBe('text');
    digitar(f, 'documento', '52998224725');
    expect(c.value).toBe('529.982.247-25');
    digitar(f, 'documento', '12abc34501de35');
    expect(c.value).toBe('12.ABC.345/01DE-35');
  });

  it('CPF com dígito errado ou repetido mostra "CPF inválido" e não salva; CNPJ errado, "CNPJ inválido"', () => {
    const f = abrir();
    preencherPasso1(f, '99999999999');
    submeter(f);
    http.expectNone('/api/conta/ativacao');
    expect(texto(f.nativeElement.querySelector('[data-erro-campo]'))).toBe('CPF inválido');
    digitar(f, 'documento', '11222333000182');
    submeter(f);
    http.expectNone('/api/conta/ativacao');
    expect(texto(f.nativeElement.querySelector('[data-erro-campo]'))).toBe('CNPJ inválido');
  });

  it('CNPJ alfanumérico válido passa e o salvo vai com a máscara que o servidor limpa', () => {
    const f = abrir();
    preencherPasso1(f, '12ABC34501DE35');
    submeter(f);
    const r = http.expectOne('/api/conta/ativacao');
    expect(r.request.body.respostas.documento).toBe('12.ABC.345/01DE-35');
    r.flush({ estado: 'rascunho', versao_do_formulario: 1, enviado_em: null, atualizado_em: null, respostas: {}, aceites_do_envio: ACEITES });
  });

  it('o erro aparece ao sair do campo, sem esperar o envio', () => {
    const f = abrir();
    digitar(f, 'documento', '11111111111');
    campo(f, 'documento').dispatchEvent(new Event('blur'));
    f.detectChanges();
    expect(texto(f.nativeElement.querySelector('[data-erro-campo]'))).toBe('CPF inválido');
  });

  function noPasso2() {
    const f = abrir();
    preencherPasso1(f, '52998224725');
    submeter(f);
    http.expectOne('/api/conta/ativacao').flush({ estado: 'rascunho', versao_do_formulario: 1, enviado_em: null, atualizado_em: null, respostas: {}, aceites_do_envio: ACEITES });
    f.detectChanges();
    return f;
  }

  it('o WhatsApp tem máscara (DD) 9XXXX-XXXX, teclado de telefone e só dígitos', () => {
    const f = noPasso2();
    const c = campo(f, 'whatsapp');
    expect(c.type).toBe('tel');
    expect(c.getAttribute('inputmode')).toBe('tel');
    digitar(f, 'whatsapp', 'a44998765432');
    expect(c.value).toBe('(44) 99876-5432');
    digitar(f, 'whatsapp', '+55 44 99876-5432');
    expect(c.value).toBe('(44) 99876-5432');
  });

  it('o rascunho salvo (55 + 11 dígitos, documento sem pontuação) volta com máscara e a edição parte do número da pessoa', () => {
    preparar();
    const f = TestBed.createComponent(AtivacaoPage);
    f.detectChanges();
    const salvo = { nome_da_clinica: 'Clínica Aurora', razao_social: 'Aurora Ltda', documento: '52998224725', cidade: 'Cidade de Teste', whatsapp: '5544998765432' };
    http.expectOne('/api/conta/ativacao').flush({ estado: 'rascunho', versao_do_formulario: 1, enviado_em: null, atualizado_em: null, respostas: salvo, aceites_do_envio: ACEITES });
    f.detectChanges();
    expect(campo(f, 'documento').value).toBe('529.982.247-25');
    submeter(f);
    const r = http.expectOne('/api/conta/ativacao');
    expect(r.request.body.respostas.whatsapp).toBe('(44) 99876-5432');
    r.flush({ estado: 'rascunho', versao_do_formulario: 1, enviado_em: null, atualizado_em: null, respostas: salvo, aceites_do_envio: ACEITES });
    f.detectChanges();
    const c = campo(f, 'whatsapp');
    expect(c.value).toBe('(44) 99876-5432');
    expect(c.getAttribute('maxlength')).toBe('20');
    digitar(f, 'whatsapp', '(44) 99876-543');
    expect(c.value).toBe('(44) 99876-543');
  });

  it('DDD inexistente, sem o 9, curto e repetido dão erro e não salvam', () => {
    const f = noPasso2();
    marcarSegunda(f);
    digitar(f, 'conversas_por_dia', '10_a_30');
    for (const [numero, erro] of [
      ['10912345678', 'DDD inválido'],
      ['11812345678', 'O celular começa com 9 depois do DDD'],
      ['1191234567', 'Falta dígito'],
      ['44999999999', 'Número inválido'],
    ]) {
      digitar(f, 'whatsapp', numero);
      submeter(f);
      http.expectNone('/api/conta/ativacao');
      expect(texto(f.nativeElement.querySelector('[data-erro-campo]'))).toContain(erro);
    }
  });

  it('celular válido segue para o servidor', () => {
    const f = noPasso2();
    digitar(f, 'whatsapp', '44998765432');
    marcarSegunda(f);
    digitar(f, 'conversas_por_dia', '10_a_30');
    submeter(f);
    const r = http.expectOne('/api/conta/ativacao');
    expect(r.request.body.respostas.whatsapp).toBe('(44) 99876-5432');
    r.flush({ estado: 'rascunho', versao_do_formulario: 1, enviado_em: null, atualizado_em: null, respostas: {}, aceites_do_envio: ACEITES });
  });

  it('o 422 do servidor aparece na tela', () => {
    const f = noPasso2();
    digitar(f, 'whatsapp', '44998765432');
    marcarSegunda(f);
    digitar(f, 'conversas_por_dia', '10_a_30');
    submeter(f);
    http.expectOne('/api/conta/ativacao').flush(
      { detail: [{ loc: ['body', 'respostas', 'whatsapp'], msg: 'Value error, informe o celular' }] },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    f.detectChanges();
    expect(texto(f.nativeElement.querySelector('[data-erro]'))).toContain('whatsapp');
  });
});
