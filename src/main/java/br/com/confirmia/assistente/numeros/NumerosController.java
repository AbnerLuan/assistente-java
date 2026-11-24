package br.com.confirmia.assistente.numeros;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.numeros.banco.ErroDeRegra;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.conexao.MaquinaDeConexao;
import br.com.confirmia.assistente.numeros.evolution.ErroEvolution;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * /api/numeros: listar, cadastrar, atualizar, excluir, sincronizar o webhook, status e desconectar. Valida o corpo e o id, confere a
 * permissão e traduz a resposta; a regra está nos casos de uso do pacote ({@link CadastroDeNumero}, {@link StatusDoNumero},
 * {@link DesconexaoDoNumero}, {@link ExclusaoDoNumero}).
 */
@RestController
class NumerosController {

	private static final String ROTA = "/api/numeros";

	private final CadastroDeNumero cadastro;
	private final StatusDoNumero statusDoNumero;
	private final DesconexaoDoNumero desconexao;
	private final ExclusaoDoNumero exclusao;
	private final SaidaDosNumeros saida;
	private final WebhookDosNumeros webhook;
	private final MaquinaDeConexao maquina;
	private final NumerosDoPerfil doPerfil;

	NumerosController(CadastroDeNumero cadastro, StatusDoNumero status, DesconexaoDoNumero desconexao, ExclusaoDoNumero exclusao,
			SaidaDosNumeros saida, WebhookDosNumeros webhook, MaquinaDeConexao maquina, NumerosDoPerfil doPerfil) {
		this.cadastro = cadastro;
		this.statusDoNumero = status;
		this.desconexao = desconexao;
		this.exclusao = exclusao;
		this.saida = saida;
		this.webhook = webhook;
		this.maquina = maquina;
		this.doPerfil = doPerfil;
	}

	// --- erros desta rota ---

	@ExceptionHandler(ErroEvolution.class)
	ResponseEntity<Falha502> falhaDaEvolution(ErroEvolution erro) {
		return NumerosDoPerfil.resposta502(erro.codigo());
	}

	@ExceptionHandler(ErroDeRegra.class)
	ResponseEntity<Map<String, String>> regra(ErroDeRegra erro) {
		return ResponseEntity.status(erro.status()).contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("detail", erro.detail()));
	}

	// --- rotas ---

	@GetMapping(ROTA)
	@ExigePermissao(funcao = "numeros", nivel = "ver")
	List<NumeroSaida> listar() {
		return saida.todos();
	}

	@PostMapping(ROTA)
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<NumeroCadastrado> cadastrar(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = ModelosDeNumero.lerNumeroIn(corpoJson, erros);
		erros.lancarSeHouver();
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(cadastro.cadastrar(corpo));
	}

	@PostMapping(ROTA + "/conectar-novo")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<ConexaoNova> conectarNovo(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = ModelosDeNumero.lerNumeroIn(corpoJson, erros);
		erros.lancarSeHouver();
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(cadastro.conectarNovo(corpo));
	}

	@GetMapping(ROTA + "/{id}/qr")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	QrSaida qr(@PathVariable("id") String idBruto) {
		Numero numero = numeroDoPerfil(idDoCaminho(idBruto), "pedir o QR");
		return maquina.qrDoNumero(numero);
	}

	@PostMapping(ROTA + "/{id}/reconectar")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	QrSaida reconectar(@PathVariable("id") String idBruto) {
		Numero numero = numeroDoPerfil(idDoCaminho(idBruto), "reconectar");
		return maquina.reconectar(numero);
	}

	@PatchMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	@ComCorpoJson
	NumeroSaida atualizar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = idDoCaminho(erros, idBruto);
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		var campos = ModelosDeNumero.lerNumeroUpdate(corpoJson, erros);
		erros.lancarSeHouver();
		return cadastro.atualizar(id, campos);
	}

	@PostMapping(ROTA + "/{id}/sincronizar-webhook")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	ResponseEntity<?> sincronizar(@PathVariable("id") String idBruto) {
		Numero numero = numeroDoPerfil(idDoCaminho(idBruto), "sincronizar o webhook");
		if (webhook.sincronizar(numero.instancia())) {
			return ResponseEntity.ok(Confirmacao.OK);
		}
		return NumerosDoPerfil.resposta502(ErroEvolution.INDISPONIVEL);
	}

	@GetMapping(ROTA + "/{id}/status")
	@ExigePermissao(funcao = "numeros", nivel = "ver")
	StatusSaida status(@PathVariable("id") String idBruto) {
		return statusDoNumero.consultar(numeroDoPerfil(idDoCaminho(idBruto), "consultar o status"));
	}

	@PostMapping(ROTA + "/{id}/desconectar")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	NumeroSaida desconectar(@PathVariable("id") String idBruto) {
		return desconexao.desconectar(numeroDoPerfil(idDoCaminho(idBruto), "desconectar"));
	}

	@DeleteMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = "numeros", nivel = "editar")
	Confirmacao excluir(@PathVariable("id") String idBruto) {
		exclusao.excluir(numeroDoPerfil(idDoCaminho(idBruto), "excluir"));
		return Confirmacao.OK;
	}

	// --- apoio ---

	private static long idDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = idDoCaminho(erros, bruto);
		erros.lancarSeHouver();
		return id;
	}

	private static Long idDoCaminho(Erros erros, String bruto) {
		return Pydantic.inteiroDoCaminho(erros, "id", bruto, 1, Long.MAX_VALUE);
	}

	/** Como numeroExistente, mas 409 se a instância for do outro perfil: nada que toque a Evolution roda sobre ela. */
	private Numero numeroDoPerfil(long id, String acao) {
		return doPerfil.numeroDoPerfil(id, acao);
	}
}
