package br.com.confirmia.assistente.conta;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.provisionamento.ConvitesDeAcesso;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * O aceite do convite da Equipe do painel do cliente (spec E): rota pública, sem sessão. A pessoa abre o link do e-mail, escolhe a senha e já entra (a resposta é a do login: o token de
 * sessão e o prazo). Só existe com a chave do painel do cliente ligada ({@code 404} sem ela; não depende da chave do cadastro, que a produção mantém fechada). Link vencido, usado ou
 * cancelado: {@code 410 link_vencido}. Nenhum token nem senha vai para log.
 */
@RestController
@NoPerfilAtendimento
class ConviteController {

	private final ConvitesDeAcesso convites;
	private final ServicoDeToken token;
	private final boolean painelDoClienteAtivo;

	ConviteController(ConvitesDeAcesso convites, ServicoDeToken token, @Value("${assistente.painel-cliente.ativo:false}") boolean painelDoClienteAtivo) {
		this.convites = convites;
		this.token = token;
		this.painelDoClienteAtivo = painelDoClienteAtivo;
	}

	@PostMapping("/api/conta/convite/aceitar")
	@SoNoAtendimento
	@SemSessao
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> aceitar(HttpServletRequest requisicao) {
		if (!painelDoClienteAtivo) {
			throw new ErroHttp(404, "Not Found");
		}
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = corpoJson == null ? null : ModelosDaConta.lerRedefinicao(corpoJson, erros);
		erros.lancarSeHouver();
		var novo = Objects.requireNonNull(corpo);
		var entrou = convites.aceitar(novo.token(), novo.senha());
		var emitida = token.emitir("u:" + entrou.usuarioId(), entrou.versaoSessao(), null);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("token", emitida.token());
		saida.put("expira_em", emitida.expiraEm());
		return ResponseEntity.ok().header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(saida);
	}
}
