package br.com.confirmia.assistente.conta;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;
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
	private final String suporteWhatsapp;
	/** O e-mail do suporte (spec U4, D15; spec CN, CN2): o de contato da empresa, público nos termos, sempre mostrado; o WhatsApp vem da configuração. */
	private final String emailDoSuporte;

	ContaController(PortaoDoNumeroNovo portao, ContaDoCliente conta, DadosDaEmpresa empresa,
			@Value("${assistente.painel-cliente.suporte-whatsapp:}") String suporteWhatsapp) {
		this.portao = portao;
		this.conta = conta;
		this.emailDoSuporte = empresa.email();
		// Mesma regra de PainelDoClienteProperties (só dígitos, 10 a 15): inválido vira "sem WhatsApp", nunca um link quebrado
		String numero = suporteWhatsapp.strip();
		this.suporteWhatsapp = numero.matches("[0-9]{10,15}") ? numero : "";
	}

	/**
	 * Onde a conta está (spec C, C2, D15): {@code situacao} do cliente, {@code formulario} ({@code nenhum|rascunho|enviado}), os {@code aceites_pendentes} e o {@code suporte} ({@code email} sempre; {@code whatsapp} só configurado, spec U4). Livre para qualquer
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
		var suporte = new LinkedHashMap<String, Object>();
		suporte.put("email", emailDoSuporte);
		suporte.put("whatsapp", suporteWhatsapp.isEmpty() ? null : suporteWhatsapp);
		saida.put("suporte", suporte);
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
