import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, catchError, of, tap } from 'rxjs';
import { PainelDoClienteService } from './painel-do-cliente.service';
import type { TemaDoPainel } from './tema.service';

// Spec P, P3 (D15): o nome de exibição e o logo do cliente. O logo só vem com o token (a rota é do próprio cliente), então o front o baixa como arquivo e o mostra por um endereço local (blob:).
export interface IdentidadeDoCliente {
  nome: string;
  nome_exibicao: string | null;
  tem_logo: boolean;
  // Spec T: a paleta do painel do cliente (deu-retorno se nunca escolheu)
  tema: TemaDoPainel;
}

// logo_base64: ausente mantém o logo, null o tira, texto o troca (PNG, JPEG ou WebP, até 256 KiB).
// tema (spec T): ausente mantém. Sem nome_exibicao nem logo_base64, o corpo muda só a paleta.
export interface GravacaoDaIdentidade {
  nome_exibicao?: string | null;
  logo_base64?: string | null;
  tema?: TemaDoPainel;
}

export const LOGO_MAXIMO_BYTES = 256 * 1024;
export const TIPOS_DE_LOGO = ['image/png', 'image/jpeg', 'image/webp'] as const;
const URL_DA_IDENTIDADE = '/api/cliente/identidade';

@Injectable({ providedIn: 'root' })
export class IdentidadeService {
  private readonly http = inject(HttpClient);
  private readonly painelService = inject(PainelDoClienteService);

  // O endereço local do logo no topo; null sem logo (o topo mostra só o nome)
  readonly logoUrl = signal<string | null>(null);
  private atual: string | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.soltar());
  }

  ler(): Observable<IdentidadeDoCliente> {
    return this.http.get<IdentidadeDoCliente>(URL_DA_IDENTIDADE);
  }

  // Grava e relê o painel: o topo de toda tela depende dele (o casco baixa o logo de novo quando o painel muda).
  gravar(corpo: GravacaoDaIdentidade): Observable<IdentidadeDoCliente> {
    return this.http
      .put<IdentidadeDoCliente>(URL_DA_IDENTIDADE, corpo)
      .pipe(tap(() => this.painelService.carregar(true).subscribe()));
  }

  // Baixa o logo quando o painel diz que há; sem logo (ou com erro), nada na tela. Só aceita os três tipos de imagem do servidor.
  carregarLogo(): void {
    if (!this.painelService.painel()?.cliente?.tem_logo) {
      this.soltar();
      return;
    }
    this.http
      .get(`${URL_DA_IDENTIDADE}/logo`, { responseType: 'blob' })
      .pipe(catchError(() => of(null)))
      .subscribe((blob) => {
        this.soltar();
        if (!blob || !(TIPOS_DE_LOGO as readonly string[]).includes(blob.type)) return;
        this.atual = URL.createObjectURL(blob);
        this.logoUrl.set(this.atual);
      });
  }

  soltar(): void {
    if (this.atual) URL.revokeObjectURL(this.atual);
    this.atual = null;
    this.logoUrl.set(null);
  }
}
