import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { AvisosComponent } from './shared/avisos';

// O layout (sidebar e topo) é o Shell, rota pai das páginas autenticadas; o login fica fora dele.
@Component({
  selector: 'app-root',
  imports: [RouterOutlet, AvisosComponent],
  host: { class: 'block h-full' },
  template: `<router-outlet /><app-avisos />`,
})
export class App {}
