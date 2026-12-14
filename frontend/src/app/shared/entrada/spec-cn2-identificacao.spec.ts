// Spec CN, CN2: a identificação da empresa (razão social, CNPJ e endereço) vem do servidor, fonte única (GET /api/conta/config, bloco empresa),
// e aparece no rodapé das telas públicas (com os links dos Termos e da Privacidade) e, só o CNPJ, no rodapé do painel do cliente.
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { EmpresaService } from '../../core/empresa.service';
import { ARQUIVO_EXISTE, MarcaService } from '../../core/marca.service';
import { AguardandoService } from '../../atendimento/aguardando.service';
import { PAINEL_DE_OPERACAO, PainelDoClienteService } from '../../cliente/painel-do-cliente.service';
import { ShellDoCliente } from '../../cliente/shell-do-cliente';
import { estabilizar, lerArquivo, texto } from '../../test/spec40';
import { MolduraDeEntrada } from './moldura-de-entrada';
import { RodapeDaEmpresa } from './rodape-da-empresa';

const EMPRESA = {
  razao_social: 'Deu Retorno Ltda',
  cnpj: '70.626.908/0001-90',
  endereco: 'Av. Sete de Setembro, 5388, cj. 903, Batel, Curitiba/PR',
  email: 'contato@deuretorno.com.br',
};

@Component({ template: '' })
class Vazio {}

@Component({
  imports: [MolduraDeEntrada],
  template: `<app-moldura-de-entrada><h1>Entrar</h1></app-moldura-de-entrada>`,
})
class TelaPublica {}

class AguardandoFalso {
  readonly total = signal<number | null>(0);
  readonly temFila = signal(false);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

function preparar(): void {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: ARQUIVO_EXISTE, useValue: () => Promise.resolve(false) },
      { provide: AguardandoService, useClass: AguardandoFalso },
    ],
  });
}

afterEach(() => localStorage.clear());

describe('CN2: a fonte única dos dados da empresa no painel', () => {
  it('o MarcaService entrega o bloco empresa da config; falha ou PESSOAL (404) deixa sem identificação', () => {
    preparar();
    const http = TestBed.inject(HttpTestingController);
    const marca = TestBed.inject(MarcaService);
    const empresa = TestBed.inject(EmpresaService);
    marca.iniciar();
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: false, google: false, email: true, empresa: EMPRESA });
    expect(empresa.dados()).toEqual(EMPRESA);
    marca.iniciar();
    http.expectOne('/api/conta/config').flush({}, { status: 404, statusText: 'Not Found' });
    expect(empresa.dados()).toBeNull();
  });

  it('bloco ausente ou malformado não vira texto: o rodapé some em vez de mostrar dado errado', () => {
    preparar();
    const empresa = TestBed.inject(EmpresaService);
    for (const ruim of [undefined, null, 'x', {}, { ...EMPRESA, cnpj: 7 }, { ...EMPRESA, razao_social: '  ' }]) {
      empresa.definir(ruim);
      expect(empresa.dados()).toBeNull();
    }
    empresa.definir({ ...EMPRESA, cnpj: ' 70.626.908/0001-90 ', extra: 'ignorado' });
    expect(empresa.dados()).toEqual(EMPRESA);
  });
});

describe('CN2: rodapé das telas públicas', () => {
  it('a moldura de entrada (entrar, cadastro, senha, espera e /termos) traz razão social, CNPJ, endereço e os links dos documentos', async () => {
    preparar();
    TestBed.inject(EmpresaService).definir(EMPRESA);
    const f = TestBed.createComponent(TelaPublica);
    await estabilizar(f);
    const el = f.nativeElement as HTMLElement;
    const rodape = el.querySelector('.moldura__conteudo [data-rodape-empresa]')!;
    expect(texto(rodape.querySelector('[data-identificacao]'))).toBe(
      'Deu Retorno Ltda · CNPJ 70.626.908/0001-90 · Av. Sete de Setembro, 5388, cj. 903, Batel, Curitiba/PR',
    );
    expect(rodape.querySelector('[data-link-termos]')!.getAttribute('href')).toBe('/termos/termos-de-uso');
    expect(texto(rodape.querySelector('[data-link-termos]'))).toBe('Termos de uso');
    expect(rodape.querySelector('[data-link-privacidade]')!.getAttribute('href')).toBe('/termos/privacidade');
    expect(texto(rodape.querySelector('[data-link-privacidade]'))).toBe('Privacidade');
    // no fim do conteúdo, depois do bloco da tela
    const filhos = Array.from(el.querySelector('.moldura__conteudo')!.children).map((c) => c.tagName.toLowerCase());
    expect(filhos.at(-1)).toBe('app-rodape-da-empresa');
  });

  it('sem os dados do servidor o rodapé não aparece (nenhum CNPJ fixo no front)', async () => {
    preparar();
    const f = TestBed.createComponent(RodapeDaEmpresa);
    await estabilizar(f);
    expect((f.nativeElement as HTMLElement).querySelector('[data-rodape-empresa]')).toBeNull();
  });

  it('nenhum arquivo do painel fixa o CNPJ ou o e-mail de contato: tudo vem da fonte única', async () => {
    for (const arquivo of [
      'src/app/shared/entrada/rodape-da-empresa.ts',
      'src/app/shared/entrada/moldura-de-entrada.ts',
      'src/app/conta/aguardando.page.ts',
      'src/app/cliente/shell-do-cliente.ts',
    ]) {
      const fonte = await lerArquivo(arquivo);
      expect(fonte, arquivo).not.toContain('70.626.908');
      expect(fonte, arquivo).not.toContain('contato@deuretorno.com.br');
    }
  });
});

describe('CN2: rodapé do painel do cliente', () => {
  async function abrirPainel(comEmpresa: boolean): Promise<HTMLElement> {
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    preparar();
    const http = TestBed.inject(HttpTestingController);
    if (comEmpresa) TestBed.inject(EmpresaService).definir(EMPRESA);
    TestBed.inject(PainelDoClienteService).painel.set({
      ...PAINEL_DE_OPERACAO,
      modo: 'cliente',
      cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
      responsavel: true,
      menu: ['inicio', 'conta'],
    });
    const f = TestBed.createComponent(ShellDoCliente);
    f.detectChanges();
    http.expectOne('/api/conta/cobranca').flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    await estabilizar(f);
    return f.nativeElement as HTMLElement;
  }

  it('o rodapé "Deu Retorno" ganha o CNPJ, no mesmo estilo discreto', async () => {
    const el = await abrirPainel(true);
    expect(texto(el.querySelector('[data-rodape]'))).toBe('Deu Retorno · CNPJ 70.626.908/0001-90');
  });

  it('sem os dados do servidor fica só "Deu Retorno"', async () => {
    const el = await abrirPainel(false);
    expect(texto(el.querySelector('[data-rodape]'))).toBe('Deu Retorno');
  });

  it('não aparece no relatório impresso', async () => {
    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    const impressao = css.slice(css.indexOf('@media print'));
    expect(impressao).toMatch(/\.cliente-rodape\s*\{\s*display:\s*none;/);
  });
});
