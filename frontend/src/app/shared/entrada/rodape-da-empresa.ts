import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { EmpresaService } from '../../core/empresa.service';

// Spec CN, CN2: o rodapé discreto das telas públicas (entrar, cadastro, senha, espera da aprovação e /termos/*), com a razão social, o CNPJ e
// o endereço da sede (Decreto 7.962/2013, art. 2º) e os links dos Termos de uso e da Privacidade. Os dados vêm do servidor (EmpresaService);
// sem eles, o rodapé não aparece.
@Component({
  selector: 'app-rodape-da-empresa',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (empresa.dados(); as e) {
      <footer class="rodape-empresa" data-rodape-empresa>
        <p class="rodape-empresa__identificacao" data-identificacao>{{ e.razao_social }} · CNPJ {{ e.cnpj }} · {{ e.endereco }}</p>
        <nav class="rodape-empresa__links" aria-label="Documentos">
          <a routerLink="/termos/termos-de-uso" data-link-termos>Termos de uso</a>
          <a routerLink="/termos/privacidade" data-link-privacidade>Privacidade</a>
        </nav>
      </footer>
    }
  `,
  styles: `
    :host {
      display: block;
      width: 100%;
      max-width: 420px;
    }
    .rodape-empresa {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-2);
      padding-top: var(--dr-esp-4);
      border-top: 1px solid var(--dr-linha);
      font-size: var(--dr-tx-12);
      line-height: 1.5;
      color: var(--dr-cinza-petroleo);
    }
    .rodape-empresa__identificacao {
      margin: 0;
      overflow-wrap: anywhere;
    }
    .rodape-empresa__links {
      display: flex;
      flex-wrap: wrap;
      gap: var(--dr-esp-4);
    }
    .rodape-empresa__links a {
      color: inherit;
      text-decoration: underline;
      text-underline-offset: 2px;
    }
  `,
})
export class RodapeDaEmpresa {
  protected readonly empresa = inject(EmpresaService);
}
