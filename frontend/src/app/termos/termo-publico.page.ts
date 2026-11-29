import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { ContaService } from '../conta/conta.service';
import { Bloco, separarCabecalho } from './markdown-de-termos';
import { TextoDoTermo } from './texto-do-termo';

// Spec U, U1 (D5): a leitura pública de um documento (sem login): /termos/:documento (a versão vigente) e
// /termos/:documento/:versao (qualquer versão guardada). O texto vem do mesmo endpoint de sempre e é desenhado
// pelo template (nunca como HTML), então nada do arquivo vira marcação.
@Component({
  selector: 'app-termo-publico-page',
  imports: [MolduraDeEntrada, RouterLink, TextoDoTermo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .termo {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-4);
      min-width: 0;
      overflow-wrap: anywhere;
    }
    .termo__meta {
      margin: 0;
      color: var(--dr-cinza-petroleo);
    }
  `,
  template: `
    <app-moldura-de-entrada pergunta="Já tem conta?" linkTexto="Entrar" linkRota="/login">
      @if (carregando()) {
        <p class="dr-subtitulo" role="status" aria-busy="true" data-carregando>
          Carregando o documento…
        </p>
      } @else if (naoEncontrado()) {
        <div class="dr-cabecalho" role="alert" data-nao-encontrado>
          <h1 class="dr-titulo">Documento não encontrado</h1>
          <p class="dr-subtitulo">Confira o endereço ou volte para o início.</p>
        </div>
        <a class="dr-botao dr-botao--contorno" routerLink="/">Voltar ao início</a>
      } @else if (falha()) {
        <div class="dr-cabecalho" role="alert" data-falha>
          <h1 class="dr-titulo">Não foi possível carregar</h1>
          <p class="dr-subtitulo">Tente de novo em instantes.</p>
        </div>
      } @else {
        <article class="termo" data-termo>
          <div class="dr-cabecalho">
            <h1 class="dr-titulo" data-titulo>{{ titulo() }}</h1>
            <p class="termo__meta" data-meta>
              Versão {{ versao() }}
              @if (data()) {
                · vigente desde {{ data() }}
              }
            </p>
          </div>
          <app-texto-do-termo [blocos]="blocos()" />
        </article>
      }
    </app-moldura-de-entrada>
  `,
})
export class TermoPublicoPage {
  private readonly rota = inject(ActivatedRoute);
  private readonly conta = inject(ContaService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly carregando = signal(true);
  protected readonly naoEncontrado = signal(false);
  protected readonly falha = signal(false);
  protected readonly titulo = signal('');
  protected readonly versao = signal('');
  protected readonly data = signal<string | null>(null);
  protected readonly blocos = signal<Bloco[]>([]);

  constructor() {
    this.rota.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((p) => {
      this.carregando.set(true);
      this.naoEncontrado.set(false);
      this.falha.set(false);
      const documento = p.get('documento') ?? '';
      const versao = p.get('versao');
      if (versao) {
        this.ler(documento, versao);
        return;
      }
      // Sem versão: a vigente (a lista é pública)
      this.conta.termos().subscribe({
        next: (lista) => {
          const vigente = lista.find((t) => t.documento === documento);
          if (vigente) this.ler(documento, vigente.versao, vigente.titulo);
          else this.parar(true);
        },
        error: (e) => this.parar(e instanceof HttpErrorResponse && e.status === 404),
      });
    });
  }

  private ler(documento: string, versao: string, tituloDaLista?: string): void {
    this.conta.texto(documento, versao).subscribe({
      next: (markdown) => {
        const { titulo: doArquivo, data, blocos } = separarCabecalho(markdown);
        const titulo = doArquivo ?? tituloDaLista ?? '';
        this.titulo.set(titulo || documento);
        this.versao.set(versao);
        this.data.set(data);
        this.blocos.set(blocos);
        this.carregando.set(false);
      },
      error: (e) =>
        this.parar(e instanceof HttpErrorResponse && (e.status === 404 || e.status === 400)),
    });
  }

  private parar(naoEncontrado: boolean): void {
    this.naoEncontrado.set(naoEncontrado);
    this.falha.set(!naoEncontrado);
    this.carregando.set(false);
  }
}
