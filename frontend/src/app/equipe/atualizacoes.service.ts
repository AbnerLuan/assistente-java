import { Injectable, computed, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { EuService } from '../core/eu.service';
import { AtualizacaoDoSistema } from '../core/api';
import { EquipeService } from './equipe.service';

// A chave de uma entrada: a data e o título (o arquivo não repete os dois juntos).
export function chaveDaAtualizacao(a: AtualizacaoDoSistema): string {
  return `${a.data}|${a.titulo}`;
}

// Spec H, CAH.2: o selo "Novo" do menu Atualizações. A lista vem de GET /api/equipe/atualizacoes; o que o membro já viu fica no navegador dele (localStorage, uma chave por membro,
// sem migração): guarda as chaves das entradas que existiam quando ele abriu a tela. Navegador sem armazenamento: tudo conta como novo e nada quebra.
@Injectable({ providedIn: 'root' })
export class AtualizacoesService {
  private readonly equipe = inject(EquipeService);
  private readonly eu = inject(EuService);

  // null: ainda não consultou (ou a consulta falhou): o menu não mostra selo.
  readonly lista = signal<AtualizacaoDoSistema[] | null>(null);
  private readonly vistas = signal<string[] | null>(null);
  private carga: Subscription | null = null;

  readonly novas = computed(() => {
    const lista = this.lista();
    if (!lista) return 0;
    const vistas = this.vistas() ?? this.lerVistas();
    return lista.filter((a) => !vistas.includes(chaveDaAtualizacao(a))).length;
  });

  // Liga ao entrar a equipe no painel (uma consulta só); desliga ao sair.
  acompanhar(ativo: boolean): void {
    if (!ativo) {
      this.carga?.unsubscribe();
      this.carga = null;
      this.lista.set(null);
      this.vistas.set(null);
      return;
    }
    if (this.carga) return;
    this.recarregar();
  }

  // Consulta de novo (a tela chama ao abrir); falha de rede deixa a lista como estava.
  recarregar(): Subscription {
    this.carga?.unsubscribe();
    this.carga = this.equipe.atualizacoes().subscribe({
      next: (r) => this.lista.set(Array.isArray(r?.atualizacoes) ? r.atualizacoes : null),
      error: () => undefined,
    });
    return this.carga;
  }

  // As chaves das entradas já vistas por este membro (sem armazenamento: nenhuma).
  chavesVistas(): string[] {
    return this.vistas() ?? this.lerVistas();
  }

  // Marca tudo o que a lista tem como visto: o selo some.
  marcarComoVistas(lista: AtualizacaoDoSistema[]): void {
    const chaves = lista.map(chaveDaAtualizacao);
    this.lista.set(lista);
    this.vistas.set(chaves);
    try {
      localStorage.setItem(this.chave(), JSON.stringify(chaves));
    } catch {
      // sem armazenamento: o selo some só até recarregar
    }
  }

  // Uma chave por membro (o id do usuário, ou o login; o administrador, "master").
  private chave(): string {
    const eu = this.eu.eu();
    const quem = eu ? `${eu.tipo}:${eu.id ?? eu.login ?? 'dono'}` : 'ninguem';
    return `assistente.atualizacoes.vistas.${quem}`;
  }

  private lerVistas(): string[] {
    try {
      const bruto = localStorage.getItem(this.chave());
      const lido: unknown = bruto ? JSON.parse(bruto) : [];
      return Array.isArray(lido) ? lido.filter((x): x is string => typeof x === 'string') : [];
    } catch {
      return [];
    }
  }
}
