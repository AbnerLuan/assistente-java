// O token dos links do e-mail vai no fragmento (#t=...): não chega ao servidor, ao log nem ao Referer. A tela o lê e o tira da barra de endereço antes de qualquer pedido.
export function lerTokenDoLink(documento: Document): string | null {
  const m = /[#&]t=([A-Za-z0-9_-]+)/.exec(documento.location.hash);
  const janela = documento.defaultView;
  janela?.history.replaceState(janela.history.state, '', documento.location.pathname + documento.location.search);
  return m ? m[1] : null;
}
