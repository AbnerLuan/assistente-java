import { DOCUMENT, Injectable, InjectionToken, computed, inject, signal } from '@angular/core';
import { PerfilInstalacao } from './api';
import { ContaService } from '../conta/conta.service';
import { MedicaoService } from './medicao.service';
import { EmpresaService } from './empresa.service';

export const NOME_DO_ATENDIMENTO = 'Deu Retorno';
export const NOME_DO_PESSOAL = 'Assistente';
export const TITULO_DO_PESSOAL = 'Assistente - Painel';

// O nome que as telas mostram: a marca só existe no ATENDIMENTO (o PESSOAL continua "Assistente")
export function nomeDaMarca(perfil: PerfilInstalacao | null): string {
  return perfil === 'ATENDIMENTO' ? NOME_DO_ATENDIMENTO : NOME_DO_PESSOAL;
}

// Os ícones da marca (spec U, D6): o dono entrega o símbolo quadrado em public/marca/. Enquanto o arquivo não existir, o ícone de antes continua (nada quebra).
const ICONES_DA_MARCA = [
  { seletor: 'link[rel="icon"][type="image/svg+xml"]', arquivo: 'marca/favicon.svg' },
  { seletor: 'link[rel="icon"][type="image/x-icon"]', arquivo: 'marca/favicon.ico' },
  { seletor: 'link[rel="apple-touch-icon"]', arquivo: 'marca/apple-touch-icon.png' },
];

// O servidor responde o index.html para o que não existe: só vale a resposta 200 que não é HTML
export const ARQUIVO_EXISTE = new InjectionToken<(url: string) => Promise<boolean>>('ARQUIVO_EXISTE', {
  providedIn: 'root',
  factory: () => async (url: string) => {
    try {
      // GET, não HEAD: o PainelEstatico responde 405 a HEAD sob /admin (semHead)
      const r = await fetch(url);
      return r.ok && !(r.headers.get('content-type') ?? '').includes('text/html');
    } catch {
      return false;
    }
  },
});

// Spec U, U2 (D6): o perfil da instalação para as telas que ainda não têm o /api/status (login, entrada, senha) e para o título da aba. GET /api/conta/config só existe no
// ATENDIMENTO (no PESSOAL dá 404), então a resposta diz o perfil sem sessão. No PESSOAL nada muda: nome, título e ícones ficam como sempre foram.
@Injectable({ providedIn: 'root' })
export class MarcaService {
  private readonly conta = inject(ContaService);
  private readonly documento = inject(DOCUMENT);
  private readonly existe = inject(ARQUIVO_EXISTE);
  private readonly medicao = inject(MedicaoService);
  private readonly empresa = inject(EmpresaService);

  // Spec U5, U22: o servidor escreve data-perfil no <html> do ATENDIMENTO; o perfil já vale no primeiro desenho, antes do /api/status e do /api/conta/config. O PESSOAL não tem o atributo.
  readonly perfil = signal<PerfilInstalacao | null>(
    this.documento.documentElement.getAttribute('data-perfil') === 'ATENDIMENTO' ? 'ATENDIMENTO' : null,
  );
  private iconesTrocados = false;
  readonly nome = computed(() => nomeDaMarca(this.perfil()));

  // Consulta o perfil uma vez, ao abrir o app (não bloqueia a primeira tela)
  iniciar(): void {
    this.conta.config().subscribe({
      next: (c) => {
        this.definir(c && typeof c === 'object' ? 'ATENDIMENTO' : 'PESSOAL');
        // A mesma resposta diz se a medição do cadastro está ligada (spec medicao-do-cadastro): sem pedido a mais
        this.medicao.configurar(c?.medicao);
        // Spec CN, CN2: e a identificação da empresa, para os rodapés
        this.empresa.definir(c?.empresa);
      },
      // Com o atributo do servidor o perfil já é conhecido: uma falha desta consulta não o desfaz
      // (e os ícones da marca trocam do mesmo jeito)
      error: () => {
        this.definir(this.perfil() === 'ATENDIMENTO' ? 'ATENDIMENTO' : 'PESSOAL');
        this.medicao.configurar(null);
        this.empresa.definir(null);
      },
    });
  }

  definir(perfil: PerfilInstalacao): void {
    if (this.perfil() === perfil && (perfil !== 'ATENDIMENTO' || this.iconesTrocados)) return;
    this.perfil.set(perfil);
    if (perfil !== 'ATENDIMENTO') return;
    this.iconesTrocados = true;
    // O título da aba ("<Tela> · Deu Retorno") é do TituloDaPagina (W1, D12), que reage a esta troca de perfil
    for (const icone of ICONES_DA_MARCA) {
      const link = this.documento.querySelector<HTMLLinkElement>(icone.seletor);
      if (!link) continue;
      void this.existe(icone.arquivo).then((ok) => {
        if (ok) link.setAttribute('href', icone.arquivo);
      });
    }
  }
}
