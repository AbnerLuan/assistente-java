package br.com.confirmia.assistente.conta;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;
import br.com.confirmia.assistente.base.equipe.provisionamento.PreCadastro;
import br.com.confirmia.assistente.base.equipe.provisionamento.RedefinicaoDeSenha;
import br.com.confirmia.assistente.base.equipe.provisionamento.Verificacao;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.google.ConfigDoGoogle;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import br.com.confirmia.assistente.base.seguranca.SoComCadastroAberto;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * O cadastro por e-mail e a senha esquecida (spec C, C2, D2, D5, D6 e D16): rotas públicas, todas atrás da chave {@code assistente.conta.cadastro-aberto} (desligada, {@code 404}),
 * menos {@code GET /api/conta/config}, que a tela consulta para saber se mostra o cadastro. Cadastro, reenvio e "esqueci a senha" respondem sempre {@code 202 {"ok": true}}: nenhuma
 * resposta revela se um e-mail existe. Verificar o e-mail já abre a sessão (a resposta é a do login), para a pessoa cair direto na tela de espera. Nenhum token, e-mail ou senha vai
 * para log.
 */
@RestController
@NoPerfilAtendimento
class CadastroController {

	private static final String LINK_VENCIDO = "link_vencido";

	private final PreCadastro preCadastro;
	private final Verificacao verificacao;
	private final RedefinicaoDeSenha redefinicao;
	private final ServicoDeToken token;
	private final EnvioDeEmail envio;
	private final boolean cadastroAberto;
	private final ConfigDoGoogle google;
	private final ConfigDaMedicao medicao;
	private final DadosDaEmpresa empresa;

	CadastroController(PreCadastro preCadastro, Verificacao verificacao, RedefinicaoDeSenha redefinicao, ServicoDeToken token, EnvioDeEmail envio,
			ConfigDoGoogle google, ConfigDaMedicao medicao, DadosDaEmpresa empresa,
			@Value("${assistente.conta.cadastro-aberto:false}") boolean cadastroAberto) {
		this.empresa = empresa;
		this.preCadastro = preCadastro;
		this.verificacao = verificacao;
		this.redefinicao = redefinicao;
		this.token = token;
		this.envio = envio;
		this.cadastroAberto = cadastroAberto;
		this.google = google;
		this.medicao = medicao;
	}

	/** O que a tela precisa saber antes de mostrar "Criar conta", mais a identificação da empresa (spec CN, CN2): nunca {@code 404}. */
	@GetMapping("/api/conta/config")
	@SoNoAtendimento
	@SemSessao
	Map<String, Object> config() {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("cadastro_aberto", cadastroAberto);
		saida.put("google", google.disponivel());
		saida.put("email", envio.ligado());
		var aMedir = medicao.paraATela();
		if (aMedir != null) {
			saida.put("medicao", aMedir);
		}
		// Spec CN, CN2: a identificação da empresa para o rodapé das telas públicas e do painel (dados públicos do CNPJ)
		saida.put("empresa", empresa.paraATela());
		return saida;
	}

	@PostMapping("/api/conta/cadastro")
	@SoNoAtendimento
	@SoComCadastroAberto
	@SemSessao
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> cadastrar(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		erros.lancarSeHouver();
		if (!ModelosDaConta.iscaPreenchida(corpoJson)) {
			var corpo = ModelosDaConta.lerCadastro(corpoJson, erros);
			erros.lancarSeHouver();
			var novo = Objects.requireNonNull(corpo);
			preCadastro.cadastrar(new PreCadastro.Pedido(novo.nome(), novo.email(), requisicao.getRemoteAddr()));
		}
		return aceito();
	}

	@PostMapping("/api/conta/verificar")
	@SoNoAtendimento
	@SoComCadastroAberto
	@SemSessao
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> verificar(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = corpoJson == null ? null : ModelosDaConta.lerVerificacao(corpoJson, erros);
		erros.lancarSeHouver();
		var novo = Objects.requireNonNull(corpo);
		var verificado = verificacao.verificar(novo.token(), novo.senha(), novo.aceites(), requisicao.getRemoteAddr(), requisicao.getHeader("User-Agent"))
				.orElseThrow(() -> new ErroHttp(410, LINK_VENCIDO));
		var emitida = token.emitir("u:" + verificado.usuarioId(), 1L, null);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("token", emitida.token());
		saida.put("expira_em", emitida.expiraEm());
		return ResponseEntity.ok().header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(saida);
	}

	@PostMapping("/api/conta/verificar/reenviar")
	@SoNoAtendimento
	@SoComCadastroAberto
	@SemSessao
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> reenviar(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		@Nullable
		String email = corpoJson == null ? null : ModelosDaConta.lerSoEmail(corpoJson, erros);
		erros.lancarSeHouver();
		preCadastro.reenviar(Objects.requireNonNull(email), requisicao.getRemoteAddr());
		return aceito();
	}

	@PostMapping("/api/conta/senha/esqueci")
	@SoNoAtendimento
	@SoComCadastroAberto
	@SemSessao
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> esqueci(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		@Nullable
		String email = corpoJson == null ? null : ModelosDaConta.lerSoEmail(corpoJson, erros);
		erros.lancarSeHouver();
		redefinicao.esqueci(Objects.requireNonNull(email), requisicao.getRemoteAddr());
		return aceito();
	}

	@PostMapping("/api/conta/senha/redefinir")
	@SoNoAtendimento
	@SoComCadastroAberto
	@SemSessao
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> redefinir(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = corpoJson == null ? null : ModelosDaConta.lerRedefinicao(corpoJson, erros);
		erros.lancarSeHouver();
		var novo = Objects.requireNonNull(corpo);
		redefinicao.redefinir(novo.token(), novo.senha());
		return ResponseEntity.ok().header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(Map.of("ok", true));
	}

	private static ResponseEntity<Map<String, Object>> aceito() {
		return ResponseEntity.status(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(Map.of("ok", true));
	}
}
