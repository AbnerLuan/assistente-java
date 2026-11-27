package br.com.confirmia.assistente.conta;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.limites.PortaoDoNumeroNovo;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;

/** O que o painel precisa saber da conta do cliente logado (spec C, C1, D14). */
@RestController
@NoPerfilAtendimento
class ContaController {

	private final PortaoDoNumeroNovo portao;
	private final ContaDoCliente conta;

	ContaController(PortaoDoNumeroNovo portao, ContaDoCliente conta) {
		this.portao = portao;
		this.conta = conta;
	}

	/**
	 * Onde a conta está (spec C, C2, D15): {@code situacao} do cliente, {@code formulario} ({@code nenhum|rascunho|enviado}) e os {@code aceites_pendentes}. Livre para qualquer
	 * usuário do cliente, inclusive o de um cliente {@code pendente}: é por aqui que a tela de "aguardando ativação" sabe onde está.
	 */
	@GetMapping("/api/conta/situacao")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> situacao() {
		var situacao = conta.situacao();
		var saida = new LinkedHashMap<String, Object>();
		saida.put("situacao", situacao.situacao());
		saida.put("formulario", situacao.formulario());
		saida.put("aceites_pendentes", situacao.aceitesPendentes().stream().map(p -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("documento", p.documento());
			item.put("titulo", p.titulo());
			item.put("versao", p.versao());
			return item;
		}).toList());
		return saida;
	}

	/** {@code prefixo_conexao}: com o que o identificador de uma conexão nova começa ({@code atend-c<id>-}); vazio para o cliente da instalação, que não tem regra. */
	@GetMapping("/api/conta")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> conta() {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("prefixo_conexao", portao.prefixoDoCliente());
		return saida;
	}
}
