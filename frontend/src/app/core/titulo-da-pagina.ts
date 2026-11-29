import { Injectable, effect, inject } from '@angular/core';
import { Title } from '@angular/platform-browser';
import { RouterStateSnapshot, TitleStrategy } from '@angular/router';
import { EuService } from './eu.service';
import { MarcaService } from './marca.service';

export const MARCA_NO_TITULO = 'Deu Retorno';

// W1, D12: no ATENDIMENTO o título da aba leva a marca ("Início · Deu Retorno"); no PESSOAL fica só o nome da tela, como sempre.
// O perfil vem do /api/eu e, antes do login, do MarcaService (spec U, D6), que lê o perfil pela config da conta.
@Injectable({ providedIn: 'root' })
export class TituloDaPagina extends TitleStrategy {
  private readonly titulo = inject(Title);
  private readonly eu = inject(EuService);
  private readonly marca = inject(MarcaService);

  // O nome da tela atual: quando o perfil chega depois da navegação (config da conta ou /api/eu), o título é refeito
  private nome: string | undefined;

  constructor() {
    super();
    effect(() => {
      this.eu.eu();
      this.marca.perfil();
      this.aplicar();
    });
  }

  override updateTitle(estado: RouterStateSnapshot): void {
    this.nome = this.buildTitle(estado);
    this.aplicar();
  }

  // Spec Z, E10: a tela que só sabe o nome depois de carregar (o documento dos termos) troca o nome da aba; a próxima navegação volta ao título da rota
  definirNome(nome: string): void {
    this.nome = nome;
    this.aplicar();
  }

  private aplicar(): void {
    const nome = this.nome;
    if (nome === undefined) return;
    this.titulo.setTitle((this.eu.eu()?.perfil ?? this.marca.perfil()) === 'ATENDIMENTO' ? `${nome} · ${MARCA_NO_TITULO}` : nome);
  }
}
