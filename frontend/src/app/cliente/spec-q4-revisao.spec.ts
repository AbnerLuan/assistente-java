// Achados do revisor da Q3 tratados na Q4: (1) o aceite fixo do celular não cobre o fim da página; (2) o nome da clínica não perde a edição feita durante o salvamento.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { estabilizar, lerArquivo } from '../test/spec40';
import { IdentidadeDoClienteCard } from './identidade-do-cliente';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { TERMO_DE_RISCO, WhatsappPage } from './whatsapp.page';

@Component({ template: '' })
class VazioDaRevisao {}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: 'Aurora', tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'whatsapp', 'conta'],
};

let http: HttpTestingController;

function preparar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: VazioDaRevisao }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
}

afterEach(() => localStorage.clear());

describe('A faixa de aceite fixa reserva espaço na área que rola', () => {
  it('a página marca a classe enquanto o termo está pendente e o casco soma a altura da faixa ao padding e ao scroll-padding', async () => {
    preparar();
    const fixture = TestBed.createComponent(WhatsappPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([]);
    http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
    http.expectOne('/api/conta/termos').flush([{ documento: TERMO_DE_RISCO, titulo: 'Termo', versao: '1', sha256: 'x', exige_novo_aceite: false }]);
    http.expectOne('/api/conta/aceites').flush([]);
    await estabilizar(fixture, 2);
    http.match(`/api/conta/termos/${TERMO_DE_RISCO}/1`).forEach((r) => r.flush('Texto.'));
    await estabilizar(fixture, 2);
    expect((fixture.nativeElement as HTMLElement).classList.contains('wa-com-aceite')).toBe(true);
    fixture.destroy();

    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    const i = css.indexOf('.cliente-conteudo:has(.wa-com-aceite)');
    expect(i).toBeGreaterThan(0);
    expect(css.lastIndexOf('@media (max-width: 44.999rem)', i)).toBeGreaterThan(css.lastIndexOf('}\n\n', i) - 400);
    const regra = css.slice(i, css.indexOf('}', i));
    const soma = 'calc(var(--otz-iza-reserve) + var(--otz-control-height-lg) * 2 + var(--otz-space-md) * 3)';
    expect(regra).toContain(`padding-bottom: ${soma}`);
    expect(regra).toContain(`scroll-padding-block-end: ${soma}`);
  });

  it('sem termo pendente a classe não existe', async () => {
    preparar();
    const fixture = TestBed.createComponent(WhatsappPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([]);
    http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
    http.expectOne('/api/conta/termos').flush([]);
    http.expectOne('/api/conta/aceites').flush([]);
    await estabilizar(fixture, 2);
    expect((fixture.nativeElement as HTMLElement).classList.contains('wa-com-aceite')).toBe(false);
    fixture.destroy();
  });
});

describe('Nome da clínica em Minha conta: salvar ao sair do campo', () => {
  async function abrir() {
    preparar();
    const fixture = TestBed.createComponent(IdentidadeDoClienteCard);
    fixture.detectChanges();
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    const campo = el.querySelector('#identidade-nome') as HTMLInputElement;
    const digitar = async (v: string) => {
      campo.value = v;
      campo.dispatchEvent(new Event('input', { bubbles: true }));
      await estabilizar(fixture);
    };
    const puts = () => http.match((r) => r.method === 'PUT' && r.url === '/api/cliente/identidade');
    const aviso = () => (el.querySelector('[data-salvo]')?.textContent ?? '').replace(/\s+/g, ' ').trim();
    const painelLido = () => http.match('/api/cliente/painel').forEach((r) => r.flush(PAINEL));
    return { fixture, el, campo, digitar, puts, aviso, painelLido };
  }

  it('salva no blur, com o nome novo, e mostra "Salvo"', async () => {
    const { fixture, campo, digitar, puts, aviso, painelLido } = await abrir();
    await digitar('Nova');
    campo.dispatchEvent(new Event('blur'));
    await estabilizar(fixture);
    const pedidos = puts();
    expect(pedidos).toHaveLength(1);
    expect(pedidos[0].request.body).toEqual({ nome_exibicao: 'Nova' });
    pedidos[0].flush({ tema: 'deu-retorno' });
    painelLido();
    await estabilizar(fixture);
    expect(aviso()).toContain('Salvo');
  });

  it('não salva se o nome não mudou', async () => {
    const { fixture, campo, puts } = await abrir();
    campo.dispatchEvent(new Event('blur'));
    await estabilizar(fixture);
    expect(puts()).toHaveLength(0);
  });

  it('Enter seguido de blur salva uma vez', async () => {
    const { fixture, el, campo, digitar, puts } = await abrir();
    await digitar('Nova');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit', { cancelable: true }));
    campo.dispatchEvent(new Event('blur'));
    await estabilizar(fixture);
    expect(puts()).toHaveLength(1);
  });

  it('editar durante o salvamento grava o valor novo e não diz "Salvo" para o antigo', async () => {
    const { fixture, campo, digitar, puts, aviso, painelLido } = await abrir();
    await digitar('Primeiro');
    campo.dispatchEvent(new Event('blur'));
    await estabilizar(fixture);
    const [primeiro] = puts();
    expect(primeiro.request.body).toEqual({ nome_exibicao: 'Primeiro' });
    await digitar('Segundo');
    primeiro.flush({ tema: 'deu-retorno' });
    painelLido();
    await estabilizar(fixture);
    expect(aviso()).not.toContain('Salvo');
    const [segundo] = puts();
    expect(segundo.request.body).toEqual({ nome_exibicao: 'Segundo' });
    segundo.flush({ tema: 'deu-retorno' });
    painelLido();
    await estabilizar(fixture);
    expect(aviso()).toContain('Salvo');
  });
});
