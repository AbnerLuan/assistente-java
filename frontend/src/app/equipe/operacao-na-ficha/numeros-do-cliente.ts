import { HttpClient } from '@angular/common/http';
import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Numero } from '../../core/api';
import { AcessoNaFicha } from '../qualidade-da-ia/acesso-na-ficha';

// Spec O, O4: os números do cliente da ficha (para o filtro por número da aba Conversas), pelo acesso da equipe a ele. O que ainda está em voo ao sair da aba é descartado.
@Injectable()
export class NumerosDoCliente {
  private readonly http = inject(HttpClient);
  private readonly acesso = inject(AcessoNaFicha);
  private readonly destruida = inject(DestroyRef);

  readonly numeros = signal<Numero[]>([]);

  carregar(): void {
    this.http
      .get<Numero[]>('/api/numeros', { context: this.acesso.httpContext() })
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({ next: (lista) => this.numeros.set(Array.isArray(lista) ? lista : []), error: () => this.numeros.set([]) });
  }
}
