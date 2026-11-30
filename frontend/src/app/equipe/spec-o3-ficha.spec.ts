// Spec O, O3: o bloco "WhatsApp e IA" da ficha do cliente leva ao "Ver como" na página do número. API simulada; dados sintéticos.
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { FichaDoCliente } from '../core/api';
import { FichaClientePage } from './ficha-cliente.page';
import { VerComoService } from './ver-como.service';

const FICHA = {
  cliente: {
    id: 3,
    nome: 'Negócio Sintético',
    situacao: 'ativo',
    criado_em: '2026-09-01T10:00:00',
  },
  conta: null,
  assinatura: null,
  resumo: null,
  avisos: {},
  acessos: [],
  suporte: { minutos_mes: 0, ultimos: [] },
  cadastro: null,
  proximo_passo: null,
} as unknown as FichaDoCliente;

describe('Ficha: WhatsApp e IA (O3)', () => {
  it('mostra o bloco e o botão abre o "Ver como" do cliente no Meu WhatsApp, de onde a equipe abre todas as abas', () => {
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: '3' }) } },
        },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const abrir = vi
      .spyOn(TestBed.inject(VerComoService), 'abrir')
      .mockImplementation(() => undefined);
    const f = TestBed.createComponent(FichaClientePage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/3').flush(FICHA);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-bloco=whatsapp-e-ia]')?.textContent).toContain('WhatsApp e IA');
    (el.querySelector('[data-abrir-whatsapp]') as HTMLButtonElement).click();
    expect(abrir).toHaveBeenCalledWith(3, 'whatsapp');
    // a ficha também pede os dados cadastrais (spec D): outro bloco, fora desta checagem
    http.match((r) => r.url.endsWith('/dados-cadastrais'));
    http.verify();
    localStorage.clear();
  });
});
