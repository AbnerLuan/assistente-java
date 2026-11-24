package br.com.confirmia.assistente.base.erro;

import java.util.List;
import java.util.Map;

/** Um item da lista de validação do pydantic v2 no FastAPI: type, loc, msg, input e, se houver, ctx (sem url). */
public record ErroDeCampo(String tipo, List<Object> loc, String msg, Object entrada, Map<String, Object> ctx) {
}
