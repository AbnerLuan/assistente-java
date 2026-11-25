package br.com.confirmia.assistente.atendimento;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.ResolvedorDoCliente;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.seguranca.SemSessao;

import jakarta.servlet.http.HttpServletRequest;

/**
 * O callback do gateway da empresa (retorno.py, seção 5 do contrato): {@code POST /gateway/retorno}. Rota pública (sem sessão do painel): a
 * autenticação é o token de retorno em {@code Authorization: Bearer <token>}, comparado em tempo constante, e a cifra do payload. A URL é
 * fixa: o token fica fora do caminho. Só existe no modo gateway (no síncrono, 404) e só no ATENDIMENTO (no PESSOAL o bean nem existe).
 * Depois do token, como o webhook (garantia 4), sempre {@code 200 {"ok": true}}: o tratamento é síncrono e curto (decifrar e entregar o
 * resultado à tarefa do pedido), sem I/O de rede nem de WhatsApp, e todo descarte vira log e fila, sem o conteúdo. O corpo é lido cru do
 * InputStream (qualquer Content-Type, nada de getParameter) e só depois do token.
 */
@RestController("retornoDaIntegracao")
@NoPerfilAtendimento
class RetornoDoGatewayController {

	private static final Logger log = LoggerFactory.getLogger(RetornoDoGatewayController.class);

	private final ConfigDaEmpresa config;
	private final EsperasDoGateway esperas;
	private final ResolvedorDoCliente resolvedor;

	RetornoDoGatewayController(ConfigDaEmpresa config, EsperasDoGateway esperas, ResolvedorDoCliente resolvedor) {
		this.config = config;
		this.esperas = esperas;
		this.resolvedor = resolvedor;
	}

	/** O corpo como texto, com o Content-Length (o Starlette sempre manda; o Jackson em Map sairia em chunked). */
	private static ResponseEntity<String> json(int status, String corpo) {
		return ResponseEntity.status(status).contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(corpo);
	}

	private static final String NAO_ENCONTRADO = "{\"detail\":\"Not Found\"}";
	private static final String OK = "{\"ok\":true}";
	private static final String NAO_OK = "{\"ok\":false}";

	/** Sem esta rota o Spring daria 404 por outro caminho; fica explícito: a barra final não entrega nem redireciona (CA28b.4). */
	@PostMapping("/gateway/retorno/")
	@SemSessao
	ResponseEntity<String> comBarra() {
		return json(404, NAO_ENCONTRADO);
	}

	@PostMapping("/gateway/retorno")
	@SemSessao
	ResponseEntity<String> retorno(HttpServletRequest pedido) {
		if (!config.gateway()) {
			return json(404, NAO_ENCONTRADO);
		}
		// Antes de ler o corpo: sem o token certo, nada do que veio é lido. O cliente vem da chave de retorno (F2b, D10)
		var cliente = clienteDaChave(Collections.list(pedido.getHeaders("Authorization")));
		if (cliente.isEmpty()) {
			return json(401, NAO_OK);
		}
		// Autenticado: sempre 200, e nenhuma exceção sai daqui
		try {
			ContextoDoCliente.naRota(cliente.get(), () -> tratar(lerCorpo(pedido)));
		}
		catch (Exception erro) {
			log.error("Gateway da empresa: falha ao tratar um retorno ({})", erro.getClass().getSimpleName());
		}
		return json(200, OK);
	}

	/** O corpo até o limite; null se passou dele (para de ler ali). */
	private static byte[] lerCorpo(HttpServletRequest pedido) throws IOException {
		byte[] lido = pedido.getInputStream().readNBytes(ClienteDoEndpoint.LIMITE_CORPO + 1);
		return lido.length > ClienteDoEndpoint.LIMITE_CORPO ? null : lido;
	}

	/** O retorno já lido. Null = entregue à tarefa do pedido; senão o código do descarte. */
	String tratar(byte[] corpo) {
		if (corpo == null) {
			esperas.descartar("corpo_grande", null);
			return "corpo_grande";
		}
		Object envelope;
		try {
			envelope = JsonDoPythonLido.lerBytes(corpo);
		}
		catch (RuntimeException | StackOverflowError invalido) {
			envelope = null;
		}
		if (!(envelope instanceof Map<?, ?> mapa) || !(mapa.get("payload") instanceof String payload)) {
			esperas.descartar("json_invalido", null);
			return "json_invalido";
		}
		Map<String, Object> dados;
		try {
			dados = CifraDoGateway.decifrar(payload, config.chave());
		}
		catch (CifraDoGateway.ErroCifra invalida) {
			esperas.descartar("cifra_invalida", null);
			return "cifra_invalida";
		}
		if (!(dados.get("idPedido") instanceof String idPedido) || idPedido.isEmpty()) {
			esperas.descartar("sem_id_pedido", null);
			return "sem_id_pedido";
		}
		String codigo = esperas.resolver(idPedido, dados);
		if (codigo != null) {
			esperas.descartar(codigo, idPedido);
			return codigo;
		}
		String legivel = EsperasDoGateway.idLegivel(idPedido);
		log.info("Gateway da empresa: retorno do pedido {} aceito", legivel != null ? legivel : "-");
		return null;
	}

	/**
	 * Um único {@code Authorization}, no esquema Bearer (sem diferenciar maiúsculas no esquema) e com o token de retorno. Mais de um
	 * cabeçalho, outro esquema ou token vazio: recusado. Em bytes e em tempo constante.
	 */
	private java.util.Optional<IdDoCliente> clienteDaChave(List<String> cabecalhos) {
		if (cabecalhos.size() != 1) {
			return java.util.Optional.empty();
		}
		String valor = cabecalhos.getFirst();
		int espaco = valor.indexOf(' ');
		String esquema = espaco < 0 ? valor : valor.substring(0, espaco);
		String token = espaco < 0 ? "" : valor.substring(espaco + 1);
		if (!esquema.toLowerCase(Locale.ROOT).equals("bearer") || token.isEmpty()) {
			return java.util.Optional.empty();
		}
		return resolvedor.doTokenDoGateway(token, config.retornoToken());
	}
}
