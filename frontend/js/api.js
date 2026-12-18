async function request(path, data) {
    const options = data === undefined ? {} : {
        method: "POST",
        body: new URLSearchParams(data)
    };
    let response;
    try {
        response = await fetch("/api/" + path, options);
    } catch (error) {
        if (!(error instanceof TypeError)) throw error;
        const message = "Cannot reach the inventory server. Check the START.bat window and restore the connection.";
        throw new Error(data === undefined ? message : message + " The save could not be confirmed.", { cause: error });
    }
    const result = await response.json();
    if (!response.ok) {
        const error = new Error(result.error);
        error.status = response.status;
        throw error;
    }
    return result;
}
