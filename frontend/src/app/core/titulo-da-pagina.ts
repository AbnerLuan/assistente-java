import { Injectable, inject } from '@angular/core';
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

  override updateTitle(estado: RouterStateSnapshot): void {
    const nome = this.buildTitle(estado);
    if (nome === undefined) return;
    this.titulo.setTitle((this.eu.eu()?.perfil ?? this.marca.perfil()) === 'ATENDIMENTO' ? `${nome} · ${MARCA_NO_TITULO}` : nome);
  }
}
