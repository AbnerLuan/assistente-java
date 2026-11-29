// Spec C, C3: o formulário de ativação em passos, a tela "aguardando ativação" com o que falta e o login do cliente pendente levado a ela. API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, Router, UrlTree } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { AguardandoPage } from './aguardando.page';
import { AtivacaoPage } from './ativacao.page';
import { pendenteGuard } from './pendente.guard';

const ACEITES = [
  { documento: 'contrato-de-servico', titulo: 'Contrato de serviço', versao: '1' },
  { documento: 'tratamento-de-dados', titulo: 'Acordo de tratamento de dados', versao: '1' },
  { documento: 'termo-do-teste', titulo: 'Termo do teste', versao: '1' },
  { documento: 'termo-de-risco-da-conexao', titulo: 'Termo de risco da conexão', versao: '1' },
];

function vazio(estado: 'nenhum' | 'rascunho' | 'enviado' = 'nenhum', respostas = {}) {
  return { estado, versao_do_formulario: 1, enviado_em: null, atualizado_em: null, respostas, aceites_do_envio: ACEITES };
}

let http: HttpTestingController;

function preparar(): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
}

const digitar = (el: HTMLElement, campo: string, valor: string) => {
  const c = el.querySelector<HTMLInputElement>(`[data-campo="${campo}"]`)!;
  c.value = valor;
  c.dispatchEvent(new Event(c.tagName === 'SELECT' ? 'change' : 'input'));
};

afterEach(() => {
  http.verify();
  localStorage.clear();
});

describe('Formulário de ativação (C3)', () => {
  function abrir(estado: 'nenhum' | 'rascunho' | 'enviado' = 'nenhum', respostas = {}) {
    preparar();
    const f = TestBed.createComponent(AtivacaoPage);
    f.detectChanges();
    http.expectOne('/api/conta/ativacao').flush(vazio(estado, respostas));
    f.detectChanges();
    return f;
  }
  const submeter = (f: { nativeElement: HTMLElement; detectChanges(): void }) => {
    f.nativeElement.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
  };

  it('campo obrigatório vazio não salva nem avança e marca os campos', () => {
    const f = abrir();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-titulo-do-passo]')?.textContent).toContain('Sua clínica');
    expect(el.querySelector('[data-progresso]')?.textContent).toContain('Passo 1 de 4');
    submeter(f);
    http.expectNone('/api/conta/ativacao');
    expect(el.querySelector('[data-erro]')?.textContent).toContain('Corrija os campos marcados');
    expect(el.querySelectorAll('.otz-campo--invalido').length).toBe(4);
  });

  it('cada passo salva o rascunho e o último pede os quatro aceites e envia; a tela vai para a espera', () => {
    const f = abrir();
    const el = f.nativeElement as HTMLElement;
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

    digitar(el, 'nome_da_clinica', ' Clínica Aurora ');
    digitar(el, 'razao_social', 'Aurora Estética Ltda');
    digitar(el, 'documento', '11.222.333/0001-81');
    digitar(el, 'cidade', 'Cidade de Teste');
    submeter(f);
    let r = http.expectOne('/api/conta/ativacao');
    expect(r.request.method).toBe('PUT');
    // só o que foi escrito (cortado nas pontas), mais o nicho que já vem escolhido
    expect(r.request.body).toEqual({
      respostas: { nicho: 'estetica', nome_da_clinica: 'Clínica Aurora', razao_social: 'Aurora Estética Ltda', documento: '11.222.333/0001-81', cidade: 'Cidade de Teste' },
    });
    r.flush(vazio('rascunho'));
    f.detectChanges();
    expect(el.querySelector('[data-titulo-do-passo]')?.textContent).toContain('Atendimento');

    digitar(el, 'whatsapp', '(11) 91234-5678');
    digitar(el, 'horario_de_atendimento', 'Seg a sex, 9h às 18h');
    digitar(el, 'conversas_por_dia', '10_a_30');
    submeter(f);
    r = http.expectOne('/api/conta/ativacao');
    expect(r.request.body.respostas).toMatchObject({ whatsapp: '(11) 91234-5678', conversas_por_dia: '10_a_30' });
    r.flush(vazio('rascunho'));
    f.detectChanges();

    // o passo dos serviços: o opcional pode ficar vazio
    expect(el.querySelector('[data-titulo-do-passo]')?.textContent).toContain('Serviços');
    digitar(el, 'servicos_e_precos', 'Limpeza de pele: R$ 150');
    submeter(f);
    r = http.expectOne('/api/conta/ativacao');
    r.flush(vazio('rascunho'));
    f.detectChanges();

    // os termos: um checkbox por documento, com o link do texto
    expect(el.querySelector('[data-titulo-do-passo]')?.textContent).toContain('Termos');
    const caixas = el.querySelectorAll<HTMLInputElement>('[data-aceite] input[type=checkbox]');
    expect(caixas.length).toBe(4);
    expect(el.querySelector<HTMLAnchorElement>('[data-documento="termo-do-teste"] a')?.getAttribute('href')).toBe('/termos/termo-do-teste/1');
    submeter(f);
    http.expectNone('/api/conta/ativacao/enviar');
    expect(el.querySelector('[data-erro]')?.textContent).toContain('Aceite todos os documentos');
    caixas.forEach((c) => {
      c.checked = true;
      c.dispatchEvent(new Event('change'));
    });
    f.detectChanges();
    submeter(f);
    // salva o último passo e então envia, com os quatro aceites na versão vigente
    http.expectOne('/api/conta/ativacao').flush(vazio('rascunho'));
    const envio = http.expectOne('/api/conta/ativacao/enviar');
    expect(envio.request.method).toBe('POST');
    expect(envio.request.body).toEqual({
      aceites: ACEITES.map((a) => ({ documento: a.documento, versao: a.versao })),
    });
    envio.flush({ ...vazio('enviado'), enviado_em: '2026-11-27T12:00:00Z' });
    expect(navegar).toHaveBeenCalledWith('/conta/aguardando');
  });

  it('Voltar mostra o passo anterior com o que já foi escrito', () => {
    const f = abrir('rascunho', { nome_da_clinica: 'Clínica Aurora', razao_social: 'R', documento: '11222333000181', cidade: 'C' });
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector<HTMLInputElement>('[data-campo="nome_da_clinica"]')!.value).toBe('Clínica Aurora');
    expect(el.querySelector('[data-voltar]')).toBeNull();
    submeter(f);
    http.expectOne('/api/conta/ativacao').flush(vazio('rascunho'));
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('[data-voltar]')!.click();
    f.detectChanges();
    expect(el.querySelector('[data-titulo-do-passo]')?.textContent).toContain('Sua clínica');
    expect(el.querySelector<HTMLInputElement>('[data-campo="cidade"]')!.value).toBe('C');
  });

  it('um formulário já enviado leva direto à tela de espera', () => {
    preparar();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const f = TestBed.createComponent(AtivacaoPage);
    f.detectChanges();
    http.expectOne('/api/conta/ativacao').flush(vazio('enviado'));
    expect(navegar).toHaveBeenCalledWith('/conta/aguardando');
  });

  it('409 ao salvar (já enviado em outra aba) leva à espera; 422 mostra o erro do servidor; falha ao abrir deixa tentar de novo', () => {
    const f = abrir();
    const el = f.nativeElement as HTMLElement;
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    digitar(el, 'nome_da_clinica', 'A');
    digitar(el, 'razao_social', 'B');
    digitar(el, 'documento', '123');
    digitar(el, 'cidade', 'C');
    submeter(f);
    http.expectOne('/api/conta/ativacao').flush(
      { detail: [{ loc: ['body', 'respostas', 'documento'], msg: 'Value error, informe o CPF (11 dígitos) ou o CNPJ (14 caracteres)' }] },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    f.detectChanges();
    expect(el.querySelector('[data-erro]')?.textContent).toContain('documento');
    expect(navegar).not.toHaveBeenCalled();
    submeter(f);
    http.expectOne('/api/conta/ativacao').flush({ detail: 'formulario_enviado' }, { status: 409, statusText: 'Conflict' });
    expect(navegar).toHaveBeenCalledWith('/conta/aguardando');

    preparar2();
  });

  function preparar2(): void {
    const g = TestBed.createComponent(AtivacaoPage);
    g.detectChanges();
    http.expectOne('/api/conta/ativacao').flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    g.detectChanges();
    expect((g.nativeElement as HTMLElement).querySelector('[data-erro-carga]')).not.toBeNull();
  }
});

describe('Aguardando ativação com o que falta (C3)', () => {
  function abrirEspera(formulario: 'nenhum' | 'rascunho' | 'enviado') {
    preparar();
    const f = TestBed.createComponent(AguardandoPage);
    f.detectChanges();
    http.expectOne('/api/conta/situacao').flush({ situacao: 'pendente', formulario, aceites_pendentes: [] });
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  it('sem formulário: diz o que falta e leva a preencher', () => {
    const el = abrirEspera('nenhum');
    expect(el.querySelector('[data-falta-formulario]')).not.toBeNull();
    expect(el.querySelector('[data-etapa="formulario"]')?.textContent).toContain('não preenchido');
    expect(el.querySelector('[data-preencher]')?.textContent).toContain('Preencher o formulário');
    expect(el.querySelector('[data-preencher]')?.getAttribute('href')).toBe('/conta/ativacao');
  });

  it('rascunho: continua o formulário', () => {
    const el = abrirEspera('rascunho');
    expect(el.querySelector('[data-etapa="formulario"]')?.textContent).toContain('em andamento');
    expect(el.querySelector('[data-preencher]')?.textContent).toContain('Continuar o formulário');
  });

  it('enviado: em análise, sem botão de preencher', () => {
    const el = abrirEspera('enviado');
    expect(el.querySelector('[data-em-analise]')).not.toBeNull();
    expect(el.querySelector('[data-etapa="equipe"]')?.textContent).toContain('em análise');
    expect(el.querySelector('[data-preencher]')).toBeNull();
    expect(el.querySelector('[data-aguardando]')).not.toBeNull();
  });
});

describe('Login do cliente pendente (C3)', () => {
  function rodarGuarda(tipo: 'usuario' | 'master', perfil: 'ATENDIMENTO' | 'PESSOAL' = 'ATENDIMENTO') {
    preparar();
    TestBed.inject(EuService).eu.set({ tipo, id: 4, login: 'ana@clinica.example', nome: 'Ana', trocar_senha: false, perfil, permissoes: {} } as never);
    return TestBed.runInInjectionContext(() => pendenteGuard({} as never, {} as never));
  }

  it('o usuário pendente que cairia em "sem acesso" vai para "aguardando ativação"', () => {
    let destino: unknown = null;
    (rodarGuarda('usuario') as import('rxjs').Observable<boolean | UrlTree>).subscribe((r) => (destino = r));
    http.expectOne('/api/conta/situacao').flush({ situacao: 'pendente', formulario: 'nenhum', aceites_pendentes: [] });
    expect(String(destino)).toBe('/conta/aguardando');
  });

  it('outro usuário sem função (conta ativa) fica em "sem acesso"', () => {
    let destino: unknown = null;
    (rodarGuarda('usuario') as import('rxjs').Observable<boolean | UrlTree>).subscribe((r) => (destino = r));
    http.expectOne('/api/conta/situacao').flush({ situacao: 'ativo', formulario: 'nenhum', aceites_pendentes: [] });
    expect(destino).toBe(true);
  });

  it('o erro da consulta deixa o "sem acesso" de sempre', () => {
    let destino: unknown = null;
    (rodarGuarda('usuario') as import('rxjs').Observable<boolean | UrlTree>).subscribe((r) => (destino = r));
    http.expectOne('/api/conta/situacao').flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    expect(destino).toBe(true);
  });

  it('a equipe e o PESSOAL nem perguntam', () => {
    expect(rodarGuarda('master')).toBe(true);
    http.expectNone('/api/conta/situacao');
  });

  it('o usuário do PESSOAL nem pergunta', () => {
    expect(rodarGuarda('usuario', 'PESSOAL')).toBe(true);
    http.expectNone('/api/conta/situacao');
  });
});
